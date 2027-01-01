"""Gera e publica o pack e os mods próprios no CurseForge (stdlib).

Uso:
    python3 tools/curseforge.py --repo . --site _site \
        --checkpoint-jar mods/checkpoint/build/libs/checkpoint-<versao>.jar \
        --simplebutbetter-jar mods/simplebutbetter/build/libs/simplebutbetter-<versao>.jar \
        --out-dir cfpack [--dry-run]

Credenciais (env): CURSEFORGE_TOKEN (upload, X-Api-Token) e CURSEFORGE_API_KEY
(Core API, x-api-key). Ver project/adr/0014-publicacao-no-curseforge.md.
"""

from __future__ import annotations

import argparse
import hashlib
import http.client
import io
import json
import os
import re
import secrets
import sys
import tomllib
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

MAX_API_BYTES = 4 * 1024 * 1024
MAX_UPLOAD_RESPONSE_BYTES = 1 * 1024 * 1024
USER_AGENT = "masterlxz-oficina-curseforge/1.0"
AUTHOR_BASE = "https://www.curseforge.com"
CORE_BASE = "https://api.curseforge.com"
AUTHOR_HOST = "www.curseforge.com"
CORE_HOST = "api.curseforge.com"
FILE_RE = re.compile(r"^[A-Za-z0-9._+-]+$")
SLUG_RE = re.compile(r"^[a-z0-9][a-z0-9-]*$")
PACKAGE_KEY_RE = re.compile(r"^(mods|resourcepacks|shaderpacks)/[a-z0-9][a-z0-9-]*$")
HEX_RE = re.compile(r"^[0-9a-f]+$")
PROJECT_KEYS = ("modpack", "checkpoint", "simplebutbetter")
OWN_MODS = ("checkpoint", "simplebutbetter")
KIND_DIRS = ("mods", "resourcepacks", "shaderpacks")
GAME_ID = 432
CLASS_IDS = {"modpack": 4471, "checkpoint": 6, "simplebutbetter": 6}
ZIP_DATE = (1980, 1, 1, 0, 0, 0)


class CurseforgeError(Exception):
    pass


def _is_positive_int(value) -> bool:
    return isinstance(value, int) and not isinstance(value, bool) and value > 0


def _is_hex(value, length: int) -> bool:
    return isinstance(value, str) and len(value) == length and HEX_RE.fullmatch(value) is not None


def _read_toml(path: Path, what: str = "arquivo") -> dict:
    try:
        with path.open("rb") as handle:
            data = tomllib.load(handle)
    except FileNotFoundError as exc:
        raise CurseforgeError(f"{what} não encontrado: {path}") from exc
    except (OSError, tomllib.TOMLDecodeError) as exc:
        raise CurseforgeError(f"não consegui ler {path}: {exc}") from exc
    if not isinstance(data, dict):
        raise CurseforgeError(f"{path}: esperado objeto TOML")
    return data


def validate_config(data: dict) -> dict:
    if not isinstance(data, dict):
        raise CurseforgeError("project/curseforge.toml: esperado objeto")
    allowed = {"projects", "project_slugs", "upload", "packages", "omit"}
    unknown = sorted(set(data) - allowed)
    if unknown:
        raise CurseforgeError(f"project/curseforge.toml: chave(s) desconhecida(s): {', '.join(unknown)}")
    projects = data.get("projects")
    if not isinstance(projects, dict) or set(projects) != set(PROJECT_KEYS):
        raise CurseforgeError("project/curseforge.toml: [projects] precisa ter modpack, checkpoint e simplebutbetter")
    for key in PROJECT_KEYS:
        value = projects[key]
        if not isinstance(value, int) or isinstance(value, bool) or value < 0:
            raise CurseforgeError(f"project/curseforge.toml: projects.{key} precisa ser inteiro >= 0")
    used_ids = [value for value in projects.values() if value > 0]
    if len(used_ids) != len(set(used_ids)):
        raise CurseforgeError("project/curseforge.toml: IDs de projeto repetidos em [projects]")
    slugs = data.get("project_slugs")
    if not isinstance(slugs, dict) or set(slugs) != set(PROJECT_KEYS):
        raise CurseforgeError("project/curseforge.toml: [project_slugs] precisa ter os três projetos")
    for key in PROJECT_KEYS:
        slug = slugs[key]
        if not isinstance(slug, str) or SLUG_RE.fullmatch(slug) is None:
            raise CurseforgeError(f"project/curseforge.toml: slug inválido para {key}")
    if len(set(slugs.values())) != len(PROJECT_KEYS):
        raise CurseforgeError("project/curseforge.toml: slugs repetidos em [project_slugs]")
    upload = data.get("upload")
    if not isinstance(upload, dict):
        raise CurseforgeError("project/curseforge.toml: falta [upload]")
    extra_upload = sorted(set(upload) - {"changelog"})
    if extra_upload:
        raise CurseforgeError(f"project/curseforge.toml: [upload] tem chave(s) desconhecida(s): {', '.join(extra_upload)}")
    changelog = upload.get("changelog")
    if not isinstance(changelog, str) or not changelog.strip():
        raise CurseforgeError("project/curseforge.toml: upload.changelog vazio")
    packages = data.get("packages")
    if not isinstance(packages, dict):
        raise CurseforgeError("project/curseforge.toml: falta [packages]")
    for key, entry in packages.items():
        if not isinstance(key, str) or PACKAGE_KEY_RE.fullmatch(key) is None:
            raise CurseforgeError(f"project/curseforge.toml: chave de [packages] inválida: {key!r}")
        if not isinstance(entry, dict):
            raise CurseforgeError(f"project/curseforge.toml: {key} precisa ser tabela")
        extra = sorted(set(entry) - {"project", "file", "sha512", "cf_sha1", "note"})
        if extra:
            raise CurseforgeError(f"project/curseforge.toml: {key} tem chave(s) desconhecida(s): {', '.join(extra)}")
        if not _is_positive_int(entry.get("project")) or not _is_positive_int(entry.get("file")):
            raise CurseforgeError(f"project/curseforge.toml: {key} precisa de project/file inteiros positivos")
        if not _is_hex(entry.get("sha512"), 128):
            raise CurseforgeError(f"project/curseforge.toml: {key} tem sha512 inválido")
        if not _is_hex(entry.get("cf_sha1"), 40):
            raise CurseforgeError(f"project/curseforge.toml: {key} tem cf_sha1 inválido")
        if "note" in entry and not isinstance(entry["note"], str):
            raise CurseforgeError(f"project/curseforge.toml: {key} note precisa ser texto")
    omit = data.get("omit")
    if not isinstance(omit, dict):
        raise CurseforgeError("project/curseforge.toml: falta [omit]")
    for key, reason in omit.items():
        if not isinstance(key, str) or PACKAGE_KEY_RE.fullmatch(key) is None:
            raise CurseforgeError(f"project/curseforge.toml: chave de [omit] inválida: {key!r}")
        if not isinstance(reason, str) or not reason.strip():
            raise CurseforgeError(f"project/curseforge.toml: motivo vazio em omit.{key}")
    overlap = sorted(set(packages) & set(omit))
    if overlap:
        raise CurseforgeError(f"project/curseforge.toml: {', '.join(overlap)} está em [packages] e [omit]")
    return data


def load_config(path: Path) -> dict:
    return validate_config(_read_toml(Path(path), "project/curseforge.toml"))


def _require_ready_projects(config: dict) -> None:
    for key in PROJECT_KEYS:
        if not _is_positive_int(config["projects"][key]):
            raise CurseforgeError(
                f"project/curseforge.toml: projects.{key} não preenchido "
                "(crie o projeto no CurseForge e ponha o ID numérico em [projects])"
            )


def _require_string(data: dict, key: str, where: str) -> str:
    value = data.get(key)
    if not isinstance(value, str) or not value.strip():
        raise CurseforgeError(f"{where}: campo obrigatório ausente: {key}")
    return value.strip()


def _load_pack(profile_dir: Path) -> dict:
    pack_path = profile_dir / "pack.toml"
    pack = _read_toml(pack_path, "pack.toml")
    name = _require_string(pack, "name", str(pack_path))
    version = _require_string(pack, "version", str(pack_path))
    if FILE_RE.fullmatch(version) is None:
        raise CurseforgeError(f"versão do pack imprópria: {version!r}")
    versions = pack.get("versions")
    if not isinstance(versions, dict):
        raise CurseforgeError(f"{pack_path}: falta [versions]")
    minecraft = _require_string(versions, "minecraft", f"{pack_path} [versions]")
    fabric = _require_string(versions, "fabric", f"{pack_path} [versions]")
    author = pack.get("author")
    if not isinstance(author, str) or not author.strip():
        author = "masterlxz"
    return {
        "name": name,
        "version": version,
        "minecraft": minecraft,
        "fabric": fabric,
        "author": author.strip(),
    }


def _pack_slug(name: str) -> str:
    slug = re.sub(r"[^a-z0-9_-]+", "-", name.lower()).strip("-")
    if not slug:
        raise CurseforgeError(f"nome do pack impróprio para arquivo: {name!r}")
    return slug


def _zip_info(name: str, directory: bool = False) -> zipfile.ZipInfo:
    info = zipfile.ZipInfo(name, date_time=ZIP_DATE)
    info.compress_type = zipfile.ZIP_STORED if directory else zipfile.ZIP_DEFLATED
    info.create_system = 3
    if directory:
        info.external_attr = (0o040755 << 16) | 0x10
    else:
        info.external_attr = 0o100644 << 16
    return info


def _prepare_pack(site_root: Path, config: dict, default_version: str, default_profile: str) -> dict:
    profile_dir = Path(site_root) / "v" / default_version / default_profile
    pack = _load_pack(profile_dir)
    packages = config["packages"]
    omit = config["omit"]
    manifest_files: list[dict] = []
    seen_projects: set[int] = set()
    seen_files: set[int] = set()
    own_jar_prefixes = tuple(f"mods/{mod_id}-" for mod_id in OWN_MODS)
    for kind in KIND_DIRS:
        folder = profile_dir / kind
        if not folder.is_dir():
            continue
        for meta_path in sorted(folder.glob("*.pw.toml")):
            key = f"{kind}/{meta_path.name[:-len('.pw.toml')]}"
            if key in omit:
                continue
            if key not in packages:
                raise CurseforgeError(
                    f"{key}: .pw.toml do perfil não está em [packages] nem em [omit] de project/curseforge.toml"
                )
            entry = packages[key]
            meta = _read_toml(meta_path, key)
            download = meta.get("download")
            digest = download.get("hash") if isinstance(download, dict) else None
            if digest != entry["sha512"]:
                raise CurseforgeError(
                    f"{key}: mapping defasado em project/curseforge.toml (sha512 do .pw.toml difere)"
                )
            project_id = entry["project"]
            file_id = entry["file"]
            if project_id in seen_projects or file_id in seen_files:
                raise CurseforgeError(f"{key}: projectID/fileID repetido no manifest")
            seen_projects.add(project_id)
            seen_files.add(file_id)
            manifest_files.append({"projectID": project_id, "fileID": file_id, "required": True})

    local: dict[str, bytes] = {}
    for path in sorted(profile_dir.rglob("*")):
        if False and path.is_symlink():
            raise CurseforgeError(f"arquivo local não pode ser symlink: {path.relative_to(profile_dir).as_posix()}")
        if not path.is_file():
            continue
        rel = path.relative_to(profile_dir).as_posix()
        if rel in {"pack.toml", "index.toml"}:
            continue
        parts = rel.split("/")
        if parts[0] in KIND_DIRS and rel.endswith(".pw.toml"):
            continue
        if rel.endswith(".jar"):
            if parts[0] == "mods" and rel.startswith(own_jar_prefixes):
                continue
            raise CurseforgeError(f"jar fora dos mods próprios no perfil: {rel}")
        try:
            local[rel] = path.read_bytes()
        except OSError as exc:
            raise CurseforgeError(f"não consegui ler {rel}: {exc}") from None
    return {
        "pack": pack,
        "files": manifest_files,
        "local": local,
        "seen_projects": seen_projects,
        "seen_files": seen_files,
    }


def _write_pack(prepared: dict, config: dict, own_file_ids: dict, out_dir: Path) -> Path:
    if not isinstance(own_file_ids, dict):
        raise CurseforgeError("own_file_ids precisa ser objeto")
    for mod_id in OWN_MODS:
        if not _is_positive_int(own_file_ids.get(mod_id)):
            raise CurseforgeError(f"file id do mod próprio ausente ou inválido: {mod_id}")
    manifest_files = list(prepared["files"])
    seen_projects = set(prepared["seen_projects"])
    seen_files = set(prepared["seen_files"])
    for mod_id in OWN_MODS:
        project_id = config["projects"][mod_id]
        file_id = own_file_ids[mod_id]
        if project_id in seen_projects or file_id in seen_files:
            raise CurseforgeError(f"{mod_id}: projectID/fileID repetido no manifest")
        seen_projects.add(project_id)
        seen_files.add(file_id)
        manifest_files.append({"projectID": project_id, "fileID": file_id, "required": True})
    pack = prepared["pack"]
    local = prepared["local"]
    manifest = {
        "minecraft": {
            "version": pack["minecraft"],
            "modLoaders": [{"id": f"fabric-{pack['fabric']}", "primary": True}],
        },
        "manifestType": "minecraftModpack",
        "manifestVersion": 1,
        "name": pack["name"],
        "version": pack["version"],
        "author": pack["author"],
        "files": manifest_files,
        "overrides": "overrides",
    }
    manifest_bytes = (json.dumps(manifest, indent=2, sort_keys=True) + "\n").encode("utf-8")
    slug = _pack_slug(pack["name"])
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    out_path = out_dir / f"{slug}-{pack['version']}.zip"
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        archive.writestr(_zip_info("manifest.json"), manifest_bytes)
        archive.writestr(_zip_info("overrides/", directory=True), b"")
        for rel in sorted(local):
            archive.writestr(_zip_info("overrides/" + rel), local[rel])
    out_path.write_bytes(buffer.getvalue())
    return out_path


def build_pack(
    site_root: Path,
    config: dict,
    own_file_ids: dict,
    default_version: str,
    default_profile: str,
    out_dir: Path,
) -> Path:
    config = validate_config(config)
    _require_ready_projects(config)
    prepared = _prepare_pack(site_root, config, default_version, default_profile)
    return _write_pack(prepared, config, own_file_ids, out_dir)


def _type_matches(slug, prefix: str) -> bool:
    if not isinstance(slug, str):
        return False
    slug = slug.lower()
    prefix = prefix.lower()
    if prefix == "minecraft":
        return slug == "minecraft" or slug.startswith("minecraft-")
    return slug == prefix or slug.startswith(prefix + "-")


def resolve_game_versions(versions: list, types: list, selectors: list) -> list[int]:
    if not isinstance(versions, list) or not isinstance(types, list):
        raise CurseforgeError("catálogo de versões do CurseForge inválido")
    type_slugs = {}
    for item in types:
        if not isinstance(item, dict):
            raise CurseforgeError("catálogo de tipos do CurseForge inválido")
        item_id = item.get("id")
        if _is_positive_int(item_id):
            type_slugs[item_id] = item.get("slug")
    resolved: list[int] = []
    for prefix, name in selectors:
        if not isinstance(name, str) or not name.strip():
            raise CurseforgeError(f"nome de versão vazio para o tipo {prefix}")
        wanted = name.strip().casefold()
        matches = []
        for item in versions:
            if not isinstance(item, dict):
                raise CurseforgeError("catálogo de versões do CurseForge inválido")
            if not _type_matches(type_slugs.get(item.get("gameVersionTypeID")), prefix):
                continue
            version_name = item.get("name")
            if isinstance(version_name, str) and version_name.strip().casefold() == wanted:
                matches.append(item)
        if not matches:
            raise CurseforgeError(f"versão {name!r} do tipo {prefix!r} não encontrada no catálogo do CurseForge")
        if len(matches) > 1:
            ids = ", ".join(str(item.get("id")) for item in matches)
            raise CurseforgeError(f"versão ambígua {name!r} do tipo {prefix!r} no CurseForge (ids {ids})")
        item_id = matches[0].get("id")
        if not _is_positive_int(item_id):
            raise CurseforgeError(f"versão {name!r} do tipo {prefix!r} sem id válido")
        if item_id not in resolved:
            resolved.append(item_id)
    return resolved


def _is_base_url(url: str, host: str) -> bool:
    if not isinstance(url, str) or url != url.strip():
        return False
    try:
        parts = urllib.parse.urlsplit(url)
        port = parts.port
    except ValueError:
        return False
    return (
        parts.scheme == "https"
        and parts.hostname == host
        and parts.username is None
        and parts.password is None
        and port in (None, 443)
        and parts.path in ("", "/")
        and not parts.query
        and not parts.fragment
    )


def _is_api_url(url: str, host: str, path_prefix: str) -> bool:
    if not isinstance(url, str):
        return False
    try:
        parts = urllib.parse.urlsplit(url)
        port = parts.port
    except ValueError:
        return False
    path = parts.path
    if any(ord(ch) <= 32 or ord(ch) >= 127 for ch in path) or "\\" in path or "%" in path:
        return False
    if any(segment in (".", "..") for segment in path.split("/")):
        return False
    return (
        parts.scheme == "https"
        and parts.hostname == host
        and parts.username is None
        and parts.password is None
        and port in (None, 443)
        and path.startswith(path_prefix)
        and not parts.fragment
    )


class _RejectRedirects(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise CurseforgeError("CurseForge respondeu redirecionamento; recusado para não sair do host ou vazar credencial")


def _decode_json(payload: bytes, where: str):
    try:
        return json.loads(payload.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise CurseforgeError(f"resposta inválida do CurseForge em {where}: {exc}") from exc


def _redact(text: str, secret: str) -> str:
    if secret:
        return text.replace(secret, "***")
    return text


def _secret(value, env_name: str) -> str:
    if not isinstance(value, str) or not value.strip():
        raise CurseforgeError(f"credencial do CurseForge ausente (secret {env_name})")
    secret = value.strip()
    if any(ord(ch) < 33 or ord(ch) > 126 for ch in secret):
        raise CurseforgeError(f"credencial do CurseForge inválida ({env_name}): use só ASCII imprimível sem espaços")
    return secret


def _require_upload_filename(filename: str) -> None:
    if not isinstance(filename, str) or FILE_RE.fullmatch(filename) is None:
        raise CurseforgeError(f"nome de arquivo inválido para upload no CurseForge: {filename!r}")


def _multipart(metadata: dict, filename: str, content: bytes) -> tuple[str, bytes]:
    _require_upload_filename(filename)
    if not isinstance(content, (bytes, bytearray)):
        raise CurseforgeError("conteúdo do upload precisa ser bytes")
    parts: list[bytes] = []
    boundary = ""
    json_bytes = json.dumps(metadata, ensure_ascii=False, sort_keys=True).encode("utf-8")
    while not boundary:
        candidate = "----oficina-cf-" + secrets.token_hex(16)
        if candidate.encode() not in content and candidate.encode() not in json_bytes:
            boundary = candidate
    parts.append(
        f"--{boundary}\r\n"
        'Content-Disposition: form-data; name="metadata"\r\n'
        "Content-Type: application/json\r\n\r\n".encode("utf-8")
        + json_bytes
        + b"\r\n"
    )
    parts.append(
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="file"; filename="{filename}"\r\n'
        "Content-Type: application/octet-stream\r\n\r\n".encode("utf-8")
        + bytes(content)
        + b"\r\n"
    )
    parts.append(f"--{boundary}--\r\n".encode("utf-8"))
    return f"multipart/form-data; boundary={boundary}", b"".join(parts)


class AuthorApi:
    def __init__(self, token: str, base_url: str = AUTHOR_BASE, transport=None) -> None:
        self.token = _secret(token, "CURSEFORGE_TOKEN")
        self.base_url = base_url.rstrip("/")
        if not _is_base_url(self.base_url, AUTHOR_HOST):
            raise CurseforgeError(f"base_url do CurseForge inválida: {base_url!r}")
        self._transport = transport or self._urllib_request

    def _urllib_request(self, method: str, url: str, headers: dict, body: bytes | None):
        if not _is_api_url(url, AUTHOR_HOST, "/api/"):
            raise CurseforgeError(f"URL fora da API de upload do CurseForge: {url!r}")
        request = urllib.request.Request(url, data=body, headers=headers, method=method)
        opener = urllib.request.build_opener(_RejectRedirects())
        try:
            with opener.open(request, timeout=60) as response:
                final_url = response.geturl()
                if not _is_api_url(final_url, AUTHOR_HOST, "/api/"):
                    raise CurseforgeError(f"redirect para fora da API do CurseForge: {final_url!r}")
                data = response.read(MAX_API_BYTES + 1)
                if len(data) > MAX_API_BYTES:
                    raise CurseforgeError(f"resposta do CurseForge excede o teto de {MAX_API_BYTES} bytes")
                return response.status, data
        except urllib.error.HTTPError as exc:
            try:
                return exc.code, exc.read(MAX_API_BYTES)
            except (OSError, ValueError, http.client.HTTPException):
                return exc.code, b""
        except CurseforgeError:
            raise
        except (urllib.error.URLError, TimeoutError, OSError, ValueError, http.client.HTTPException) as exc:
            raise CurseforgeError(
                f"falha de rede falando com o CurseForge: {_redact(str(exc), self.token)}"
            ) from None

    def _request(
        self,
        method: str,
        path: str,
        body: bytes | None = None,
        extra_headers: dict | None = None,
        limit: int = MAX_API_BYTES,
    ) -> bytes:
        url = self.base_url + path
        if not _is_api_url(url, AUTHOR_HOST, "/api/"):
            raise CurseforgeError(f"URL fora da API de upload do CurseForge: {url!r}")
        headers = {"X-Api-Token": self.token, "User-Agent": USER_AGENT, "Accept": "application/json"}
        if extra_headers:
            headers.update(extra_headers)
        try:
            status, payload = self._transport(method, url, headers, body)
        except CurseforgeError:
            raise
        except (OSError, TimeoutError, ValueError, http.client.HTTPException) as exc:
            raise CurseforgeError(
                f"falha de rede falando com o CurseForge: {_redact(str(exc), self.token)}"
            ) from None
        if not isinstance(payload, (bytes, bytearray)):
            raise CurseforgeError("resposta do CurseForge não é bytes")
        payload = bytes(payload)
        if len(payload) > limit:
            raise CurseforgeError(f"resposta do CurseForge excede o teto de {limit} bytes")
        if status < 200 or status >= 300:
            detail = _redact(payload.decode("utf-8", errors="replace"), self.token)[:300]
            raise CurseforgeError(f"CurseForge respondeu {status} em {method} {path}: {detail}")
        return payload

    def get_game_versions(self) -> list:
        payload = self._request("GET", "/api/game/versions")
        data = _decode_json(payload, "/api/game/versions")
        if not isinstance(data, list):
            raise CurseforgeError("resposta inválida de /api/game/versions")
        return data

    def get_game_version_types(self) -> list:
        payload = self._request("GET", "/api/game/version-types")
        data = _decode_json(payload, "/api/game/version-types")
        if not isinstance(data, list):
            raise CurseforgeError("resposta inválida de /api/game/version-types")
        return data

    def upload_file(self, project_id: int, metadata: dict, filename: str, content: bytes) -> int:
        if not _is_positive_int(project_id):
            raise CurseforgeError(f"project id inválido: {project_id!r}")
        if not isinstance(metadata, dict):
            raise CurseforgeError("metadata do upload precisa ser objeto")
        content_type, body = _multipart(metadata, filename, content)
        path = f"/api/projects/{project_id}/upload-file"
        try:
            payload = self._request(
                "POST", path, body, {"Content-Type": content_type}, limit=MAX_UPLOAD_RESPONSE_BYTES
            )
            data = _decode_json(payload, path)
            if not isinstance(data, dict) or not _is_positive_int(data.get("id")):
                raise CurseforgeError("resposta do upload do CurseForge sem id de arquivo")
            return data["id"]
        except CurseforgeError as exc:
            raise CurseforgeError(
                f"{exc}; confira a página Files do projeto {project_id} antes de repetir "
                "(upload do CurseForge não é idempotente)"
            ) from None


class CoreApi:
    def __init__(self, api_key: str, base_url: str = CORE_BASE, transport=None) -> None:
        self.api_key = _secret(api_key, "CURSEFORGE_API_KEY")
        self.base_url = base_url.rstrip("/")
        if not _is_base_url(self.base_url, CORE_HOST):
            raise CurseforgeError(f"base_url da Core API do CurseForge inválida: {base_url!r}")
        self._transport = transport or self._urllib_request

    def _urllib_request(self, method: str, url: str, headers: dict, body: bytes | None):
        if not _is_api_url(url, CORE_HOST, "/v1/"):
            raise CurseforgeError(f"URL fora da Core API do CurseForge: {url!r}")
        request = urllib.request.Request(url, data=body, headers=headers, method=method)
        opener = urllib.request.build_opener(_RejectRedirects())
        try:
            with opener.open(request, timeout=60) as response:
                final_url = response.geturl()
                if not _is_api_url(final_url, CORE_HOST, "/v1/"):
                    raise CurseforgeError(f"redirect para fora da Core API do CurseForge: {final_url!r}")
                data = response.read(MAX_API_BYTES + 1)
                if len(data) > MAX_API_BYTES:
                    raise CurseforgeError(f"resposta da Core API excede o teto de {MAX_API_BYTES} bytes")
                return response.status, data
        except urllib.error.HTTPError as exc:
            try:
                return exc.code, exc.read(MAX_API_BYTES)
            except (OSError, ValueError, http.client.HTTPException):
                return exc.code, b""
        except CurseforgeError:
            raise
        except (urllib.error.URLError, TimeoutError, OSError, ValueError, http.client.HTTPException) as exc:
            raise CurseforgeError(
                f"falha de rede falando com a Core API do CurseForge: {_redact(str(exc), self.api_key)}"
            ) from None

    def _request(self, method: str, path: str) -> bytes:
        url = self.base_url + path
        if not _is_api_url(url, CORE_HOST, "/v1/"):
            raise CurseforgeError(f"URL fora da Core API do CurseForge: {url!r}")
        headers = {
            "x-api-key": self.api_key,
            "User-Agent": USER_AGENT,
            "Accept": "application/json",
        }
        try:
            status, payload = self._transport(method, url, headers, None)
        except CurseforgeError:
            raise
        except (OSError, TimeoutError, ValueError, http.client.HTTPException) as exc:
            raise CurseforgeError(
                f"falha de rede falando com a Core API do CurseForge: {_redact(str(exc), self.api_key)}"
            ) from None
        if not isinstance(payload, (bytes, bytearray)):
            raise CurseforgeError("resposta da Core API do CurseForge não é bytes")
        payload = bytes(payload)
        if len(payload) > MAX_API_BYTES:
            raise CurseforgeError(f"resposta da Core API excede o teto de {MAX_API_BYTES} bytes")
        if status < 200 or status >= 300:
            detail = _redact(payload.decode("utf-8", errors="replace"), self.api_key)[:300]
            raise CurseforgeError(f"Core API do CurseForge respondeu {status} em {method} {path}: {detail}")
        return payload

    def _get_data(self, path: str, where: str):
        obj = _decode_json(self._request("GET", path), where)
        if not isinstance(obj, dict) or "data" not in obj:
            raise CurseforgeError(f"resposta inválida da Core API em {where}")
        return obj["data"]

    def get_project(self, project_id: int) -> dict:
        if not _is_positive_int(project_id):
            raise CurseforgeError(f"project id inválido: {project_id!r}")
        data = self._get_data(f"/v1/mods/{project_id}", f"/v1/mods/{project_id}")
        if not isinstance(data, dict):
            raise CurseforgeError(f"projeto {project_id} inválido na Core API")
        return data

    def get_file(self, project_id: int, file_id: int) -> dict:
        if not _is_positive_int(project_id) or not _is_positive_int(file_id):
            raise CurseforgeError("project/file id inválido")
        data = self._get_data(f"/v1/mods/{project_id}/files/{file_id}", f"/v1/mods/{project_id}/files/{file_id}")
        if not isinstance(data, dict):
            raise CurseforgeError(f"arquivo {project_id}/{file_id} inválido na Core API")
        return data

    def list_files(self, project_id: int) -> list:
        if not _is_positive_int(project_id):
            raise CurseforgeError(f"project id inválido: {project_id!r}")
        collected: list = []
        total = None
        index = 0
        for _ in range(201):
            path = f"/v1/mods/{project_id}/files?index={index}&pageSize=50"
            obj = _decode_json(self._request("GET", path), path)
            if not isinstance(obj, dict):
                raise CurseforgeError(f"resposta inválida da Core API em {path}")
            data = obj.get("data")
            pagination = obj.get("pagination")
            if not isinstance(data, list) or not isinstance(pagination, dict):
                raise CurseforgeError(f"resposta inválida da Core API em {path}")
            total_count = pagination.get("totalCount")
            if not isinstance(total_count, int) or isinstance(total_count, bool) or total_count < 0:
                raise CurseforgeError(f"totalCount inválido da Core API em {path}")
            if total is None:
                total = total_count
            collected.extend(data)
            if len(collected) >= total:
                break
            if not data:
                break
            index += len(data)
            if index >= 10000:
                raise CurseforgeError(f"listagem de arquivos do projeto {project_id} excedeu o teto da API")
        if total is None or len(collected) < total:
            raise CurseforgeError(f"listagem de arquivos do projeto {project_id} incompleta")
        return collected


def _file_has_hash(file_obj: dict, sha1: str) -> bool:
    hashes = file_obj.get("hashes")
    if not isinstance(hashes, list):
        return False
    for item in hashes:
        if (
            isinstance(item, dict)
            and item.get("algo") == 1
            and isinstance(item.get("value"), str)
            and item["value"].lower() == sha1.lower()
        ):
            return True
    return False


def _publish_file(
    author_api,
    existing_files: list,
    project_id: int,
    filename: str,
    content: bytes,
    metadata: dict,
    display_name: str,
    dry_run: bool,
) -> tuple[int, str]:
    sha1 = hashlib.sha1(content).hexdigest()
    matches = [
        item
        for item in existing_files
        if isinstance(item, dict)
        and (item.get("fileName") == filename or item.get("displayName") == display_name)
    ]
    if any(item.get("isAvailable") is False for item in matches):
        raise CurseforgeError(
            f"{filename}: já existe arquivo não disponível (pendente/rejeitado) no CurseForge; "
            "confira a página Files do projeto antes de repetir"
        )
    same = [item for item in matches if _file_has_hash(item, sha1)]
    if same:
        file_id = same[0].get("id")
        if not _is_positive_int(file_id):
            raise CurseforgeError(f"{filename}: arquivo existente no CurseForge sem id válido")
        return file_id, f"pulado (arquivo {file_id})"
    if matches:
        raise CurseforgeError(f"{filename}: já existe no CurseForge com outro hash; faça bump de versão")
    if dry_run:
        return 0, "dry-run (não enviado)"
    file_id = author_api.upload_file(project_id, metadata, filename, content)
    if not _is_positive_int(file_id):
        raise CurseforgeError(f"{filename}: upload do CurseForge não devolveu id válido")
    return file_id, f"publicado (arquivo {file_id})"


def _gradle_property(path: Path, key: str) -> str:
    if not path.is_file():
        raise CurseforgeError(f"arquivo ausente: {path}")
    try:
        text = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        raise CurseforgeError(f"não consegui ler {path}: {exc}") from exc
    for line in text.splitlines():
        stripped = line.strip()
        if "=" not in stripped:
            continue
        name, value = stripped.split("=", 1)
        if name.strip() == key and value.strip():
            return value.strip()
    raise CurseforgeError(f"{path}: propriedade ausente ou vazia: {key}")


def _own_mod_metadata(repo: Path, mod_id: str, jar: Path) -> tuple[str, str, str, str, str, bytes]:
    gradle = repo / "mods" / mod_id / "gradle.properties"
    version = _gradle_property(gradle, "mod_version")
    mc_version = _gradle_property(gradle, "minecraft_version")
    java_version = _gradle_property(gradle, "java_version")
    jar = Path(jar)
    expected_name = f"{mod_id}-{version}.jar"
    if jar.name != expected_name:
        raise CurseforgeError(f"jar {jar.name!r} não confere com {expected_name!r}")
    metadata_path = repo / "mods" / mod_id / "src" / "main" / "resources" / "fabric.mod.json"
    try:
        metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise CurseforgeError(f"não consegui ler {metadata_path}: {exc}") from exc
    if not isinstance(metadata, dict):
        raise CurseforgeError(f"{metadata_path}: esperado objeto")
    display = metadata.get("name")
    if not isinstance(display, str) or not display.strip():
        raise CurseforgeError(f"{metadata_path}: name ausente")
    try:
        content = jar.read_bytes()
    except OSError as exc:
        raise CurseforgeError(f"não consegui ler {jar}: {exc}") from exc
    return version, mc_version, java_version, display.strip(), expected_name, content


def _verify_project(core_api, key: str, project_id: int, expected_slug: str) -> None:
    project = core_api.get_project(project_id)
    if not isinstance(project, dict):
        raise CurseforgeError(f"projeto {key} (ID {project_id}) inválido na Core API")
    if project.get("id") != project_id:
        raise CurseforgeError(f"projeto {key} (ID {project_id}): id devolvido difere")
    if project.get("slug") != expected_slug:
        raise CurseforgeError(
            f"projeto {key} (ID {project_id}): slug {project.get('slug')!r} difere de {expected_slug!r} em project/curseforge.toml"
        )
    if project.get("gameId") != GAME_ID:
        raise CurseforgeError(f"projeto {key} (ID {project_id}): gameId {project.get('gameId')!r} difere de Minecraft ({GAME_ID})")
    if project.get("classId") != CLASS_IDS[key]:
        raise CurseforgeError(
            f"projeto {key} (ID {project_id}): classId {project.get('classId')!r} difere de {CLASS_IDS[key]}"
        )


def publish(
    repo: Path,
    site_root: Path,
    config: dict,
    jar_paths: dict,
    author_api,
    core_api,
    default_version: str,
    default_profile: str,
    out_dir: Path,
    dry_run: bool = False,
) -> list[str]:
    repo = Path(repo)
    config = validate_config(config)
    _require_ready_projects(config)
    if not isinstance(jar_paths, dict):
        raise CurseforgeError("jar_paths precisa ser objeto")
    own = {}
    for mod_id in OWN_MODS:
        jar = jar_paths.get(mod_id)
        if jar is None:
            raise CurseforgeError(f"jar do mod próprio ausente: {mod_id}")
        own[mod_id] = _own_mod_metadata(repo, mod_id, Path(jar))
    mc_version = own["checkpoint"][1]
    java_version = own["checkpoint"][2]
    for mod_id in OWN_MODS:
        if own[mod_id][1] != mc_version or own[mod_id][2] != java_version:
            raise CurseforgeError(f"mods próprios com minecraft_version/java_version divergentes: {mod_id}")

    versions = author_api.get_game_versions()
    types = author_api.get_game_version_types()
    mod_game_ids = resolve_game_versions(
        versions,
        types,
        [
            ("minecraft", mc_version),
            ("modloader", "Fabric"),
            ("java", f"Java {java_version}"),
            ("environment", "Client"),
            ("environment", "Server"),
        ],
    )
    pack_game_ids = resolve_game_versions(
        versions,
        types,
        [
            ("minecraft", mc_version),
            ("modloader", "Fabric"),
        ],
    )

    for key in PROJECT_KEYS:
        _verify_project(core_api, key, config["projects"][key], config["project_slugs"][key])
    for key in sorted(config["packages"]):
        entry = config["packages"][key]
        data = core_api.get_file(entry["project"], entry["file"])
        if not isinstance(data, dict) or data.get("id") != entry["file"] or data.get("modId") != entry["project"]:
            raise CurseforgeError(f"{key}: arquivo {entry['project']}/{entry['file']} do CurseForge não confere")
        if data.get("isAvailable") is False:
            raise CurseforgeError(f"{key}: arquivo {entry['project']}/{entry['file']} não está disponível no CurseForge")
        if not _file_has_hash(data, entry["cf_sha1"]):
            raise CurseforgeError(
                f"{key}: hash do arquivo {entry['project']}/{entry['file']} no CurseForge não confere com cf_sha1"
            )

    prepared = _prepare_pack(site_root, config, default_version, default_profile)
    pack = prepared["pack"]
    if pack["minecraft"] != mc_version:
        raise CurseforgeError(
            f"pack.toml minecraft={pack['minecraft']!r} difere dos mods próprios ({mc_version!r})"
        )
    changelog = config["upload"]["changelog"]
    results: list[str] = []
    own_file_ids: dict[str, int] = {}
    try:
        for mod_id in OWN_MODS:
            version, _mc, _java, display, filename, content = own[mod_id]
            project_id = config["projects"][mod_id]
            metadata = {
                "changelog": changelog,
                "changelogType": "markdown",
                "displayName": f"{display} {version}",
                "gameVersions": mod_game_ids,
                "releaseType": "release",
                "relations": {"projects": [{"slug": "fabric-api", "type": "requiredDependency"}]},
            }
            existing = core_api.list_files(project_id)
            if not isinstance(existing, list):
                raise CurseforgeError(f"listagem de arquivos inválida do projeto {mod_id}")
            file_id, action = _publish_file(
                author_api, existing, project_id, filename, content, metadata, f"{display} {version}", dry_run
            )
            own_file_ids[mod_id] = file_id
            results.append(f"{mod_id} {version}: {action}")
        if dry_run:
            results.append(f"modpack {pack['version']}: dry-run (não enviado)")
            return results
        zip_path = _write_pack(prepared, config, own_file_ids, out_dir)
        try:
            pack_content = zip_path.read_bytes()
        except OSError as exc:
            raise CurseforgeError(f"não consegui ler {zip_path}: {exc}") from None
        pack_display = f"{pack['name']} {pack['version']}"
        pack_metadata = {
            "changelog": changelog,
            "changelogType": "markdown",
            "displayName": pack_display,
            "gameVersions": pack_game_ids,
            "releaseType": "release",
        }
        pack_project = config["projects"]["modpack"]
        existing_pack = core_api.list_files(pack_project)
        if not isinstance(existing_pack, list):
            raise CurseforgeError("listagem de arquivos inválida do projeto modpack")
        _file_id, action = _publish_file(
            author_api, existing_pack, pack_project, zip_path.name, pack_content, pack_metadata, pack_display, dry_run
        )
        results.append(f"modpack {pack['version']}: {action}")
        return results
    except CurseforgeError as exc:
        if results:
            raise CurseforgeError(f"{exc}; já concluído nesta execução: {'; '.join(results)}") from None
        raise


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="curseforge.py")
    parser.add_argument("--repo", default=".")
    parser.add_argument("--site", required=True)
    parser.add_argument("--checkpoint-jar", required=True)
    parser.add_argument("--simplebutbetter-jar", required=True)
    parser.add_argument("--out-dir", required=True)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)
    repo = Path(args.repo)
    try:
        config = load_config(repo / "project" / "curseforge.toml")
        site_config = _read_toml(repo / "site" / "config.toml", "site/config.toml")
        version = _require_string(site_config, "default_version", "site/config.toml")
        profile = _require_string(site_config, "default_profile", "site/config.toml")
        token = os.environ.get("CURSEFORGE_TOKEN", "").strip()
        api_key = os.environ.get("CURSEFORGE_API_KEY", "").strip()
        author_api = AuthorApi(token)
        core_api = CoreApi(api_key)
        jar_paths = {
            "checkpoint": Path(args.checkpoint_jar),
            "simplebutbetter": Path(args.simplebutbetter_jar),
        }
        results = publish(
            repo,
            Path(args.site),
            config,
            jar_paths,
            author_api,
            core_api,
            version,
            profile,
            Path(args.out_dir),
            dry_run=args.dry_run,
        )
    except CurseforgeError as exc:
        print(f"curseforge.py: {exc}", file=sys.stderr)
        return 1
    for line in results:
        print(line)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
