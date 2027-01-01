"""Gera um .mrpack determinístico a partir do perfil composto em `_site`.

Os arquivos de terceiros apontam para o CDN do Modrinth (URL, sha1/sha512 e tamanho
obtidos da API pública por version id, conferidos contra o hash do `.pw.toml`; para
`hash-format = "sha256"` o arquivo é baixado do CDN do Modrinth com teto de 64 MiB por
arquivo e 64 MiB no total por build para conferir o sha256); os arquivos locais (jars
próprios e configs) entram em `overrides/`.
"""

from __future__ import annotations

import argparse
import hashlib
import http.client
import io
import json
import re
import sys
import time
import tomllib
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

from modrinth_url import (
    API_BASE,
    API_RETRY_ATTEMPTS,
    ApiRedirectHandler,
    is_api_url,
    is_retryable_status,
    retry_delay_seconds,
)

KIND_DIRS = ("mods", "resourcepacks", "shaderpacks")
KIND_EXT = {"mods": ".jar", "resourcepacks": ".zip", "shaderpacks": ".zip"}
MAX_DOWNLOAD_BYTES = 64 * 1024 * 1024
MAX_TOTAL_DOWNLOAD_BYTES = 64 * 1024 * 1024
MAX_API_BYTES = 4 * 1024 * 1024  # teto da resposta JSON da API; mesmo valor em modrinth_publish.py
CDN_HOST = "cdn.modrinth.com"
WINDOWS_RESERVED_NAMES = frozenset(
    ["CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$"]
    + [f"COM{i}" for i in range(1, 10)]
    + [f"LPT{i}" for i in range(1, 10)]
)
ZIP_DATE = (1980, 1, 1, 0, 0, 0)
USER_AGENT = "masterlxz-oficina-mrpack/1.0"
NAME_RE = re.compile(r"^[A-Za-z0-9._+-]+$")


class MrpackError(Exception):
    pass


class _DownloadLimitError(MrpackError):
    pass


class _CdnUrlError(MrpackError):
    pass


def _read_toml(path: Path) -> dict:
    try:
        with path.open("rb") as handle:
            return tomllib.load(handle)
    except FileNotFoundError as exc:
        raise MrpackError(f"arquivo não encontrado: {path}") from exc
    except (OSError, tomllib.TOMLDecodeError) as exc:
        raise MrpackError(f"não consegui ler {path}: {exc}") from exc


def _valid_filename(name: str) -> bool:
    if not name or name in {".", ".."} or name != name.strip() or name.endswith("."):
        return False
    if any(ch in '/\\<>:"|?*' or ch.isspace() or ord(ch) < 32 or ord(ch) == 127 for ch in name):
        return False
    return name.split(".", 1)[0].upper() not in WINDOWS_RESERVED_NAMES


def _pack_slug(name: str) -> str:
    slug = re.sub(r"[^a-z0-9_-]+", "-", name.lower()).strip("-")
    if not slug:
        raise MrpackError(f"nome do pack impróprio para arquivo: {name!r}")
    return slug


def _is_cdn_url(url: str) -> bool:
    if not isinstance(url, str):
        return False
    try:
        parts = urllib.parse.urlsplit(url)
        port = parts.port
    except ValueError:
        return False
    return (
        parts.scheme == "https"
        and parts.hostname == CDN_HOST
        and parts.username is None
        and parts.password is None
        and port in (None, 443)
        and parts.path.startswith("/")
    )


class _CdnRedirectHandler(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        target = urllib.parse.urljoin(req.full_url, newurl)
        if not _is_cdn_url(target):
            raise _CdnUrlError(f"redirect para fora do CDN do Modrinth: {target!r}")
        return super().redirect_request(req, fp, code, msg, headers, target)


_DOWNLOAD_OPENER = urllib.request.build_opener(_CdnRedirectHandler())


_API_OPENER = urllib.request.build_opener(ApiRedirectHandler(MrpackError))


def _require(data: dict, key: str, where: str) -> str:
    value = data.get(key)
    if not isinstance(value, str) or not value.strip():
        raise MrpackError(f"campo obrigatório ausente em {where}: {key}")
    return value.strip()


def _env_for_side(side: str) -> dict[str, str]:
    if side == "client":
        return {"client": "required", "server": "unsupported"}
    if side == "server":
        return {"client": "unsupported", "server": "required"}
    return {"client": "required", "server": "required"}


def _download_bytes(url: str, max_bytes: int | None = None) -> bytes:
    if max_bytes is None:
        max_bytes = MAX_DOWNLOAD_BYTES
    if not _is_cdn_url(url):
        raise _CdnUrlError(f"URL fora do CDN do Modrinth: {url!r}")
    for attempt in range(API_RETRY_ATTEMPTS):
        request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        try:
            with _DOWNLOAD_OPENER.open(request, timeout=60) as response:
                final_url = response.geturl()
                if not _is_cdn_url(final_url):
                    raise _CdnUrlError(f"download redirecionado para fora do CDN do Modrinth: {final_url!r}")
                data = response.read(max_bytes + 1)
        except (urllib.error.URLError, TimeoutError, OSError, ValueError, http.client.HTTPException) as exc:
            headers = None
            if isinstance(exc, urllib.error.HTTPError):
                headers = exc.headers
                try:
                    exc.close()
                except OSError:
                    pass
            if attempt + 1 >= API_RETRY_ATTEMPTS or not _is_retryable_fetch_error(exc):
                raise MrpackError(f"não consegui baixar {url}: {exc}") from exc
            time.sleep(retry_delay_seconds(attempt, headers))
            continue
        if len(data) > max_bytes:
            raise _DownloadLimitError(f"arquivo de {url} excede o teto de {max_bytes} bytes")
        return data
    raise AssertionError("unreachable")


def _is_retryable_fetch_error(exc: BaseException) -> bool:
    if isinstance(exc, urllib.error.HTTPError):
        return is_retryable_status(exc.code)
    return isinstance(exc, (urllib.error.URLError, TimeoutError, OSError, http.client.HTTPException))


def _fetch_version(version_id: str) -> dict:
    if not NAME_RE.fullmatch(version_id):
        raise MrpackError(f"version id inválido do Modrinth: {version_id!r}")
    url = f"{API_BASE}/version/{version_id}"
    if not is_api_url(url):
        raise MrpackError(f"URL fora da API do Modrinth: {url!r}")
    for attempt in range(API_RETRY_ATTEMPTS):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with _API_OPENER.open(request, timeout=30) as response:
                final_url = response.geturl()
                if not is_api_url(final_url):
                    raise MrpackError(f"resposta da API redirecionada para fora do Modrinth: {final_url!r}")
                data = response.read(MAX_API_BYTES + 1)
            if len(data) > MAX_API_BYTES:
                raise MrpackError(f"resposta da versão {version_id} excede o teto de {MAX_API_BYTES} bytes")
            return json.loads(data.decode("utf-8"))
        except MrpackError:
            raise
        except (urllib.error.URLError, TimeoutError, OSError, ValueError, http.client.HTTPException) as exc:
            headers = None
            if isinstance(exc, urllib.error.HTTPError):
                headers = exc.headers
                try:
                    exc.close()
                except OSError:
                    pass
            if attempt + 1 >= API_RETRY_ATTEMPTS or not _is_retryable_fetch_error(exc):
                raise MrpackError(f"não consegui consultar a versão {version_id} no Modrinth: {exc}") from exc
            time.sleep(retry_delay_seconds(attempt, headers))
    raise AssertionError("unreachable")


def _zip_info(name: str) -> zipfile.ZipInfo:
    info = zipfile.ZipInfo(name, date_time=ZIP_DATE)
    info.compress_type = zipfile.ZIP_DEFLATED
    info.create_system = 3
    info.external_attr = 0o644 << 16
    return info


def build_mrpack(
    site_root: Path,
    out_dir: Path,
    fetch_version,
    default_version: str,
    default_profile: str,
    download_bytes=None,
) -> Path:
    profile_dir = Path(site_root) / "v" / default_version / default_profile
    pack_path = profile_dir / "pack.toml"
    pack = _read_toml(pack_path)
    name = _require(pack, "name", str(pack_path))
    slug = _pack_slug(name)
    version = _require(pack, "version", str(pack_path))
    if not NAME_RE.fullmatch(version):
        raise MrpackError(f"versão do pack imprópria: {version!r}")
    description = pack.get("description", "")
    if not isinstance(description, str):
        description = ""
    versions = pack.get("versions")
    if not isinstance(versions, dict):
        raise MrpackError(f"pack.toml sem [versions]: {pack_path}")
    minecraft = _require(versions, "minecraft", str(pack_path))
    fabric = _require(versions, "fabric", str(pack_path))

    manifest_files: list[dict] = []
    local: dict[str, bytes] = {}
    seen_paths: set[str] = set()
    downloaded_bytes = 0
    for kind_dir in KIND_DIRS:
        folder = profile_dir / kind_dir
        if not folder.is_dir():
            continue
        for meta_path in sorted(folder.glob("*.pw.toml")):
            rel_meta = meta_path.relative_to(profile_dir).as_posix()
            data = _read_toml(meta_path)
            filename = _require(data, "filename", rel_meta)
            if not _valid_filename(filename):
                raise MrpackError(f"{rel_meta}: filename inválido: {filename!r}")
            if not filename.endswith(KIND_EXT[kind_dir]):
                raise MrpackError(f"{rel_meta}: filename sem a extensão esperada ({KIND_EXT[kind_dir]}): {filename!r}")
            side = data.get("side", "both")
            if not isinstance(side, str):
                side = "both"
            download = data.get("download")
            update = data.get("update")
            modrinth = update.get("modrinth") if isinstance(update, dict) else None
            if not isinstance(download, dict) or not isinstance(modrinth, dict):
                raise MrpackError(f"{rel_meta}: falta [download] ou [update.modrinth]")
            hash_format = _require(download, "hash-format", f"{rel_meta} [download]")
            expected_hash = _require(download, "hash", f"{rel_meta} [download]")
            version_id = _require(modrinth, "version", f"{rel_meta} [update.modrinth]")
            if hash_format not in {"sha1", "sha256", "sha512"}:
                raise MrpackError(f"{rel_meta}: hash-format não suportado para conferir: {hash_format}")
            api_version = fetch_version(version_id)
            candidates = api_version.get("files") if isinstance(api_version, dict) else None
            if not isinstance(candidates, list):
                raise MrpackError(f"{rel_meta}: versão {version_id} sem arquivos na API")
            chosen = None
            download_error = None
            for item in candidates:
                if not isinstance(item, dict):
                    continue
                if hash_format == "sha256":
                    url = item.get("url")
                    if not isinstance(url, str) or not _is_cdn_url(url):
                        continue
                    remaining = MAX_TOTAL_DOWNLOAD_BYTES - downloaded_bytes
                    if remaining <= 0:
                        raise MrpackError(
                            f"{rel_meta}: downloads para conferir sha256 excedem o teto total de "
                            f"{MAX_TOTAL_DOWNLOAD_BYTES} bytes"
                        )
                    limit = min(MAX_DOWNLOAD_BYTES, remaining)
                    try:
                        content = download_bytes(url) if download_bytes is not None else _download_bytes(url, limit)
                    except _CdnUrlError as exc:
                        raise MrpackError(f"{rel_meta}: {exc}") from exc
                    except _DownloadLimitError as exc:
                        if limit < MAX_DOWNLOAD_BYTES:
                            raise MrpackError(
                                f"{rel_meta}: downloads para conferir sha256 excedem o teto total de "
                                f"{MAX_TOTAL_DOWNLOAD_BYTES} bytes"
                            ) from exc
                        raise MrpackError(f"{rel_meta}: {exc}") from exc
                    except MrpackError as exc:
                        if download_error is None:
                            download_error = exc
                        continue
                    if len(content) > limit:
                        if limit < MAX_DOWNLOAD_BYTES:
                            raise MrpackError(
                                f"{rel_meta}: downloads para conferir sha256 excedem o teto total de "
                                f"{MAX_TOTAL_DOWNLOAD_BYTES} bytes"
                            )
                        raise MrpackError(f"{rel_meta}: arquivo de {url} excede o teto de {limit} bytes")
                    downloaded_bytes += len(content)
                    if hashlib.sha256(content).hexdigest() == expected_hash:
                        chosen = item
                        break
                else:
                    hashes = item.get("hashes")
                    if isinstance(hashes, dict) and hashes.get(hash_format) == expected_hash:
                        chosen = item
                        break
            if chosen is None:
                if download_error is not None:
                    raise MrpackError(
                        f"{rel_meta}: não consegui conferir o sha256 da versão {version_id}: "
                        f"{download_error}"
                    ) from download_error
                raise MrpackError(
                    f"{rel_meta}: nenhum arquivo da versão {version_id} bate com o hash do .pw.toml"
                )
            hashes = chosen.get("hashes")
            if not isinstance(hashes, dict) or not isinstance(hashes.get("sha1"), str) or not isinstance(
                hashes.get("sha512"), str
            ):
                raise MrpackError(f"{rel_meta}: API sem hashes sha1/sha512 para {version_id}")
            url = chosen.get("url")
            size = chosen.get("size")
            if not isinstance(url, str) or not isinstance(size, int):
                raise MrpackError(f"{rel_meta}: API sem url/tamanho para {version_id}")
            if not _is_cdn_url(url):
                raise MrpackError(f"{rel_meta}: URL fora do CDN do Modrinth: {url!r}")
            path = f"{kind_dir}/{filename}"
            if path in seen_paths:
                raise MrpackError(f"caminho repetido no pack: {path}")
            seen_paths.add(path)
            manifest_files.append(
                {
                    "path": path,
                    "hashes": {"sha1": hashes["sha1"], "sha512": hashes["sha512"]},
                    "env": _env_for_side(side),
                    "downloads": [url],
                    "fileSize": size,
                }
            )
    manifest_files.sort(key=lambda entry: entry["path"])

    reserved = {"pack.toml", "index.toml"}
    for path in sorted(profile_dir.rglob("*")):
        if not path.is_file():
            continue
        rel = path.relative_to(profile_dir).as_posix()
        if rel in reserved or any(rel.startswith(kind + "/") and rel.endswith(".pw.toml") for kind in KIND_DIRS):
            continue
        if path.is_symlink():
            raise MrpackError(f"arquivo local não pode ser symlink: {rel}")
        try:
            local[rel] = path.read_bytes()
        except OSError as exc:
            raise MrpackError(f"não consegui ler {rel}: {exc}") from exc

    manifest = {
        "formatVersion": 1,
        "game": "minecraft",
        "versionId": version,
        "name": name,
        "summary": description,
        "files": manifest_files,
        "dependencies": {"minecraft": minecraft, "fabric-loader": fabric},
    }
    manifest_bytes = (json.dumps(manifest, indent=4, sort_keys=True) + "\n").encode("utf-8")

    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    out_path = out_dir / f"{slug}-{version}.mrpack"
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        archive.writestr(_zip_info("modrinth.index.json"), manifest_bytes)
        for rel in sorted(local):
            archive.writestr(_zip_info("overrides/" + rel), local[rel])
    out_path.write_bytes(buffer.getvalue())
    return out_path


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="mrpack.py")
    parser.add_argument("--repo", default=".")
    parser.add_argument("--site", required=True)
    parser.add_argument("--out-dir", required=True)
    args = parser.parse_args(argv)
    repo = Path(args.repo)
    try:
        config = _read_toml(repo / "site" / "config.toml")
        version = _require(config, "default_version", "site/config.toml")
        profile = _require(config, "default_profile", "site/config.toml")
        out = build_mrpack(Path(args.site), Path(args.out_dir), _fetch_version, version, profile)
    except MrpackError as exc:
        print(f"mrpack.py: {exc}", file=sys.stderr)
        return 1
    print(out.as_posix())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
