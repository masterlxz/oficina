"""Publica os artefatos da oficina no Modrinth de forma idempotente (stdlib)."""

from __future__ import annotations

import argparse
import hashlib
import http.client
import json
import os
import re
import secrets
import sys
import time
import tomllib
import urllib.error
import urllib.request
import zipfile
import zlib
from pathlib import Path

from modrinth_url import (
    API_BASE,
    API_RETRY_ATTEMPTS,
    ApiRedirectHandler,
    is_api_url,
    is_retryable_status,
    retry_delay_seconds,
)

MAX_API_BYTES = 4 * 1024 * 1024  # teto da resposta JSON da API; mesmo valor em mrpack.py
USER_AGENT = "masterlxz-oficina-modrinth-publish/1.0"
FILE_RE = re.compile(r"^[A-Za-z0-9._+-]+$")


class PublishError(Exception):
    pass


class _HttpStatusError(PublishError):
    def __init__(self, method: str, path: str, status: int, detail: str) -> None:
        self.method = method
        self.path = path
        self.status = status
        self.detail = detail
        super().__init__(f"Modrinth respondeu {status} em {method} {path}: {detail}")


class _TransientNetworkError(PublishError):
    pass


_API_OPENER = urllib.request.build_opener(ApiRedirectHandler(PublishError))


def _decode_json(payload: bytes, where: str):
    try:
        return json.loads(payload.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise PublishError(f"resposta inválida do Modrinth em {where}: {exc}") from exc


def _require_upload_filename(filename: str) -> None:
    if not FILE_RE.fullmatch(filename):
        raise PublishError(f"nome de arquivo inválido para upload: {filename!r}")


def _multipart(data: dict, filename: str, content: bytes) -> tuple[str, bytes]:
    _require_upload_filename(filename)
    parts: list[bytes] = []
    boundary = ""
    json_bytes = json.dumps(data, ensure_ascii=False).encode("utf-8")
    while not boundary:
        candidate = "----oficina-" + secrets.token_hex(16)
        if candidate.encode() not in content and candidate.encode() not in json_bytes:
            boundary = candidate
    parts.append(
        f"--{boundary}\r\n"
        'Content-Disposition: form-data; name="data"\r\n'
        "Content-Type: application/json\r\n\r\n".encode("utf-8")
        + json_bytes
        + b"\r\n"
    )
    parts.append(
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="file"; filename="{filename}"\r\n'
        "Content-Type: application/octet-stream\r\n\r\n".encode("utf-8")
        + content
        + b"\r\n"
    )
    parts.append(f"--{boundary}--\r\n".encode("utf-8"))
    return f"multipart/form-data; boundary={boundary}", b"".join(parts)


class ModrinthApi:
    def __init__(self, token: str, base_url: str = API_BASE, request=None) -> None:
        if not token:
            raise PublishError("token do Modrinth ausente (secret MODRINTH_TOKEN)")
        self.token = token
        self.base_url = base_url.rstrip("/")
        if not is_api_url(self.base_url):
            raise PublishError(f"base_url do Modrinth inválida: {base_url!r}")
        # Transporte injetado (testes): devolve (status, headers, payload); erro transitório é
        # _TransientNetworkError e os demais erros devem ser PublishError.
        self._transport = request or self._urllib_request

    def _urllib_request(self, method: str, url: str, headers: dict, body: bytes | None):
        if not is_api_url(url):
            raise PublishError(f"URL fora da API do Modrinth: {url!r}")
        try:
            request = urllib.request.Request(url, data=body, headers=headers, method=method)
            with _API_OPENER.open(request, timeout=60) as response:
                final_url = response.geturl()
                if not is_api_url(final_url):
                    raise PublishError(f"redirect para fora da API do Modrinth: {final_url!r}")
                data = response.read(MAX_API_BYTES + 1)
                if len(data) > MAX_API_BYTES:
                    raise PublishError(f"resposta do Modrinth excede o teto de {MAX_API_BYTES} bytes")
                headers = response.headers if response.headers is not None else {}
                return response.status, headers, data
        except urllib.error.HTTPError as exc:
            headers = exc.headers if exc.headers is not None else {}
            try:
                try:
                    return exc.code, headers, exc.read(MAX_API_BYTES)
                except (OSError, ValueError, http.client.HTTPException):
                    return exc.code, headers, b""
            finally:
                try:
                    exc.close()
                except OSError:
                    pass
        except (urllib.error.URLError, TimeoutError, OSError, http.client.HTTPException) as exc:
            raise _TransientNetworkError(f"falha de rede falando com o Modrinth: {exc}") from exc
        except ValueError as exc:
            raise PublishError(f"falha de rede falando com o Modrinth: {exc}") from exc

    def _request(self, method: str, path: str, body: bytes | None = None, extra_headers: dict | None = None):
        headers = {"Authorization": self.token, "User-Agent": USER_AGENT}
        if extra_headers:
            headers.update(extra_headers)
        url = self.base_url + path
        response_headers = {}
        for attempt in range(API_RETRY_ATTEMPTS):
            # POST não é idempotente (upload de versão); só GET repete.
            can_retry = method == "GET" and attempt + 1 < API_RETRY_ATTEMPTS
            try:
                status, response_headers, payload = self._transport(method, url, headers, body)
            except _TransientNetworkError:
                if not can_retry:
                    raise
                time.sleep(retry_delay_seconds(attempt, response_headers))
                continue
            if status < 200 or status >= 300:
                if can_retry and is_retryable_status(status):
                    time.sleep(retry_delay_seconds(attempt, response_headers))
                    continue
                detail = payload.decode("utf-8", errors="replace")[:300]
                raise _HttpStatusError(method, path, status, detail)
            return payload
        raise AssertionError("unreachable")

    def get_project(self, slug: str) -> dict:
        try:
            payload = self._request("GET", f"/project/{slug}")
        except _HttpStatusError as exc:
            if exc.status == 404:
                raise PublishError(
                    f"projeto não encontrado no Modrinth: {slug} (crie-o uma vez no site): {exc}"
                ) from exc
            raise
        data = _decode_json(payload, f"/project/{slug}")
        if not isinstance(data, dict) or not isinstance(data.get("id"), str):
            raise PublishError(f"resposta sem id para o projeto {slug}")
        return data

    def list_versions(self, slug: str) -> list[dict]:
        payload = self._request("GET", f"/project/{slug}/version")
        data = _decode_json(payload, f"/project/{slug}/version")
        if not isinstance(data, list):
            raise PublishError(f"lista de versões inválida para {slug}")
        return data

    def create_version(self, data: dict, filename: str, content: bytes) -> dict:
        content_type, body = _multipart(data, filename, content)
        payload = self._request("POST", "/version", body, {"Content-Type": content_type})
        return _decode_json(payload, "POST /version")


def publish_artifact(
    api: ModrinthApi,
    slug: str,
    version: str,
    title: str,
    mc_version: str,
    loaders: list[str],
    filename: str,
    content: bytes,
    changelog: str = "",
) -> str:
    project = api.get_project(slug)
    digest = hashlib.sha512(content).hexdigest()
    existing = api.list_versions(slug)
    for item in existing:
        if not isinstance(item, dict) or item.get("version_number") != version:
            continue
        files = item.get("files")
        if isinstance(files, list):
            for entry in files:
                hashes = entry.get("hashes") if isinstance(entry, dict) else None
                if isinstance(hashes, dict) and hashes.get("sha512") == digest:
                    return "skip"
        raise PublishError(
            f"{slug}: a versão {version} já existe no Modrinth com conteúdo diferente; faça bump de versão"
        )
    data = {
        "project_id": project["id"],
        "file_parts": ["file"],
        "version_number": version,
        "name": title,
        "changelog": changelog,
        "dependencies": [],
        "game_versions": [mc_version],
        "version_type": "release",
        "loaders": list(loaders),
        "featured": False,
        "primary_file": "file",
    }
    api.create_version(data, filename, content)
    return "publicado"


def _read_toml(path: Path) -> dict:
    try:
        with path.open("rb") as handle:
            return tomllib.load(handle)
    except FileNotFoundError as exc:
        raise PublishError(f"arquivo não encontrado: {path}") from exc
    except (OSError, tomllib.TOMLDecodeError) as exc:
        raise PublishError(f"não consegui ler {path}: {exc}") from exc


def _gradle_property(path: Path, key: str) -> str:
    if not path.is_file():
        raise PublishError(f"arquivo ausente: {path}")
    try:
        text = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        raise PublishError(f"não consegui ler {path}: {exc}") from exc
    for line in text.splitlines():
        stripped = line.strip()
        if "=" not in stripped:
            continue
        name, value = stripped.split("=", 1)
        if name.strip() == key:
            value = value.strip()
            if value:
                return value
    raise PublishError(f"{path}: propriedade ausente ou vazia: {key}")


def _mod_metadata(repo: Path, mod_id: str, jar: Path) -> tuple[str, str, str, str]:
    gradle = repo / "mods" / mod_id / "gradle.properties"
    version = _gradle_property(gradle, "mod_version")
    mc_version = _gradle_property(gradle, "minecraft_version")
    expected_name = f"{mod_id}-{version}.jar"
    if jar.name != expected_name:
        raise PublishError(f"jar {jar.name!r} não confere com {expected_name!r}")
    metadata_path = repo / "mods" / mod_id / "src" / "main" / "resources" / "fabric.mod.json"
    try:
        metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise PublishError(f"não consegui ler {metadata_path}: {exc}") from exc
    display = metadata.get("name") if isinstance(metadata, dict) else None
    if not isinstance(display, str) or not display.strip():
        raise PublishError(f"nome ausente em {metadata_path}")
    try:
        content = jar.read_bytes()
    except OSError as exc:
        raise PublishError(f"não consegui ler {jar}: {exc}") from exc
    return version, mc_version, display.strip(), content  # type: ignore[return-value]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="modrinth_publish.py")
    parser.add_argument("--repo", default=".")
    parser.add_argument("--checkpoint-jar", required=True)
    parser.add_argument("--simplebutbetter-jar", required=True)
    parser.add_argument("--mrpack", required=True)
    args = parser.parse_args(argv)
    repo = Path(args.repo)
    try:
        token = os.environ.get("MODRINTH_TOKEN", "").strip()
        api = ModrinthApi(token)
        config = _read_toml(repo / "project" / "modrinth.toml")
        projects = config.get("projects")
        if not isinstance(projects, dict):
            raise PublishError("project/modrinth.toml sem [projects]")
        slugs = {}
        for key in ("modpack", "checkpoint", "simplebutbetter"):
            value = projects.get(key)
            if not isinstance(value, str) or not FILE_RE.fullmatch(value.strip()):
                raise PublishError(f"project/modrinth.toml: slug inválido para {key}")
            slugs[key] = value.strip()
        artifacts = []
        for key, mod_id, jar_arg in (
            ("checkpoint", "checkpoint", args.checkpoint_jar),
            ("simplebutbetter", "simplebutbetter", args.simplebutbetter_jar),
        ):
            version, mc_version, display, content = _mod_metadata(repo, mod_id, Path(jar_arg))
            artifacts.append((key, version, mc_version, display, Path(jar_arg).name, content))
        mrpack_path = Path(args.mrpack)
        try:
            mrpack_bytes = mrpack_path.read_bytes()
        except OSError as exc:
            raise PublishError(f"não consegui ler {mrpack_path}: {exc}") from exc
        try:
            with zipfile.ZipFile(mrpack_path) as archive:
                manifest = json.loads(archive.read("modrinth.index.json").decode("utf-8"))
        except (zipfile.BadZipFile, KeyError, ValueError, OSError, zlib.error, RuntimeError) as exc:
            raise PublishError(f".mrpack inválido {mrpack_path}: {exc}") from exc
        if not isinstance(manifest, dict):
            raise PublishError(f".mrpack inválido {mrpack_path}: manifest não é objeto")
        pack_name = manifest.get("name")
        pack_version = manifest.get("versionId")
        dependencies = manifest.get("dependencies")
        mc = dependencies.get("minecraft") if isinstance(dependencies, dict) else None
        if not all(isinstance(value, str) and value for value in (pack_name, pack_version, mc)):
            raise PublishError(".mrpack sem name/versionId/dependencies.minecraft")
        for _key, _version, _mc_version, _display, filename, _content in artifacts:
            _require_upload_filename(filename)
        _require_upload_filename(mrpack_path.name)
        results = []
        for key, version, mc_version, display, filename, content in artifacts:
            result = publish_artifact(
                api,
                slugs[key],
                version,
                f"{display} {version}",
                mc_version,
                ["fabric"],
                filename,
                content,
            )
            results.append(f"{key} {version}: {result}")
        result = publish_artifact(
            api,
            slugs["modpack"],
            pack_version,
            f"{pack_name} {pack_version}",
            mc,
            ["fabric"],
            mrpack_path.name,
            mrpack_bytes,
        )
        results.append(f"modpack {pack_version}: {result}")
    except PublishError as exc:
        print(f"modrinth_publish.py: {exc}", file=sys.stderr)
        return 1
    for line in results:
        print(line)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
