"""Monta o pack do oficina a partir dos módulos e roda `packwiz refresh`.

Uso (da raiz do repo, passando um `--mod-jar` para cada pasta `mods/<id>/`):
    python3 tools/compose.py build-all --packwiz <binario> --out _site \\
        --mod-jar checkpoint=mods/checkpoint/build/libs/checkpoint-<versao>.jar \\
        --mod-jar simplebutbetter=mods/simplebutbetter/build/libs/simplebutbetter-<versao>.jar

Regras de módulo (ver project/SPEC.md e project/adr/0001):
- `versions/<mc>/core/` é sempre incluído; `modules/<id>/` só com `mods/`, `config/`,
  `resourcepacks/`, `shaderpacks/`; perfil em `versions/<mc>/profiles/<perfil>.toml` lista
  `modules = [...]`.
- Módulo não depende de módulo; colisão de caminho (inclusive com o core) falha.
- `mods/`, `resourcepacks/` e `shaderpacks/` aceitam `*.pw.toml` no nível raiz (`mods` aponta
  para `.jar`; `resourcepacks`/`shaderpacks` para `.zip`); `shaderpacks/` só aceita metadados.
  `[option]` é proibido; URL só `https` em `cdn.modrinth.com`; hash sha1/sha256/sha512 válido;
  `update.modrinth` obrigatório e nada de CurseForge.
- .pw.toml fora dessas pastas e .jar fora de metadado são recusados. A URL precisa terminar
  na extensão da pasta (.jar em mods/, .zip em resourcepacks/shaderpacks); qualquer colisão
  de caminho (inclusive destino de metadado), ignorando caixa/Unicode NFC, falha.
- Depois do `packwiz refresh`, o pack gerado é conferido contra o composto (índice e hash).
- Jars de mods próprios (`mods/<id>/`) entram por `--mod-jar <id>=<caminho>` e viram
  arquivos soltos `mods/<id>-<versão>.jar` no pack (sem `.pw.toml`), só na versão cujo
  `minecraft_version` de `mods/<id>/gradle.properties` casa; cada `mods/<id>/` exige seu jar.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import tomllib
import unicodedata
import zipfile
from pathlib import Path
from urllib.parse import urlsplit

MODULE_ID_RE = re.compile(r"^[a-z][a-z0-9-]*$")
OUT_DIR_RE = re.compile(r"^_site[0-9A-Za-z._-]*$")
ALLOWED_HOSTS = frozenset({"cdn.modrinth.com"})
ALLOWED_SIDES = frozenset({"client", "server", "both"})
HASH_LENGTHS = {"sha1": 40, "sha256": 64, "sha512": 128}
HEX_RE = re.compile(r"^[0-9a-fA-F]+$")
ALLOWED_TOP = frozenset({"mods", "config", "resourcepacks", "shaderpacks"})
METADATA_EXTENSIONS = {"mods": ".jar", "resourcepacks": ".zip", "shaderpacks": ".zip"}
ALLOWED_MOD_KEYS = frozenset({"name", "filename", "side", "download", "update"})
ALLOWED_DOWNLOAD_KEYS = frozenset({"hash-format", "hash", "url"})
ALLOWED_UPDATE_KEYS = frozenset({"modrinth"})
ALLOWED_MODRINTH_KEYS = frozenset({"mod-id", "version"})
OUT_MARKER = ".oficina-site"
MOD_VERSION_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._+-]*$")
MAX_MOD_JAR_BYTES = 4 * 1024 * 1024
MAX_MOD_JAR_ENTRIES = 4096
MAX_MOD_METADATA_BYTES = 1024 * 1024


class ComposeError(Exception):
    pass


def _read_toml(path: Path) -> dict:
    try:
        with path.open("rb") as fh:
            return tomllib.load(fh)
    except FileNotFoundError as exc:
        raise ComposeError(f"arquivo não encontrado: {path}") from exc
    except tomllib.TOMLDecodeError as exc:
        raise ComposeError(f"TOML inválido em {path}: {exc}") from exc
    except OSError as exc:
        raise ComposeError(f"não consegui ler {path}: {exc}") from exc


def _has_forbidden_option_key(value: object) -> bool:
    if isinstance(value, dict):
        if "option" in value or "optional" in value:
            return True
        return any(_has_forbidden_option_key(v) for v in value.values())
    if isinstance(value, list):
        return any(_has_forbidden_option_key(v) for v in value)
    return False


def _reject_unknown_keys(mapping: dict, allowed: frozenset[str], prefix: str, where: Path) -> None:
    unknown = sorted(set(mapping) - set(allowed))
    if unknown:
        raise ComposeError(f"chave desconhecida em {prefix} de {where}: {', '.join(unknown)}")


def _require_str(data: dict, key: str, where: Path) -> str:
    value = data.get(key)
    if not isinstance(value, str) or not value:
        raise ComposeError(f"{key} ausente ou inválido em {where}")
    return value


def _has_space_or_control(text: str) -> bool:
    return any(ch.isspace() or ord(ch) < 32 or ord(ch) == 127 for ch in text)


def load_profile(profile_path: Path, available_modules: set[str]) -> list[str]:
    data = _read_toml(profile_path)
    raw = data.get("modules")
    if not isinstance(raw, list) or not all(isinstance(m, str) for m in raw):
        raise ComposeError(f"modules precisa ser lista de strings em {profile_path}")
    unknown_keys = sorted(set(data) - {"modules"})
    if unknown_keys:
        raise ComposeError(f"chave desconhecida em {profile_path}: {', '.join(unknown_keys)}")
    seen: set[str] = set()
    selected: list[str] = []
    for module_id in raw:
        if not MODULE_ID_RE.fullmatch(module_id):
            raise ComposeError(f"id de módulo inválido em {profile_path}: {module_id!r}")
        if module_id in seen:
            raise ComposeError(f"módulo duplicado em {profile_path}: {module_id}")
        if module_id not in available_modules:
            raise ComposeError(f"módulo desconhecido em {profile_path}: {module_id}")
        seen.add(module_id)
        selected.append(module_id)
    return selected


def _fold_path(text: str) -> str:
    return unicodedata.normalize("NFC", text).casefold()


def validate_mod_toml(meta_path: Path, folder: str = "mods") -> tuple[str, str]:
    """Valida um .pw.toml de mods/, resourcepacks/ ou shaderpacks/ e devolve (filename, mod-id)."""
    if folder not in METADATA_EXTENSIONS:
        raise ComposeError(f"pasta de metadado inválida: {folder!r}")
    data = _read_toml(meta_path)
    if _has_forbidden_option_key(data):
        raise ComposeError(f"bloco [option]/optional é proibido em {meta_path}")
    _reject_unknown_keys(data, ALLOWED_MOD_KEYS, "metadado", meta_path)
    _require_str(data, "name", meta_path)
    filename = _require_str(data, "filename", meta_path)
    if "/" in filename or "\\" in filename or filename in {".", ".."} or "\x00" in filename:
        raise ComposeError(f"filename inválido em {meta_path}: {filename!r}")
    if _has_space_or_control(filename):
        raise ComposeError(f"filename com espaço/controle em {meta_path}: {filename!r}")
    expected_ext = METADATA_EXTENSIONS[folder]
    if not filename.endswith(expected_ext):
        raise ComposeError(
            f"filename precisa terminar em {expected_ext} em {meta_path}: {filename!r}"
        )
    side = data.get("side", "both")
    if side not in ALLOWED_SIDES:
        raise ComposeError(f"side inválido em {meta_path}: {side!r}")

    download = data.get("download")
    if not isinstance(download, dict):
        raise ComposeError(f"download ausente em {meta_path}")
    _reject_unknown_keys(download, ALLOWED_DOWNLOAD_KEYS, "download", meta_path)
    hash_format = download.get("hash-format")
    if hash_format not in HASH_LENGTHS:
        raise ComposeError(f"hash-format inválido em {meta_path}: {hash_format!r}")
    digest = download.get("hash")
    if (
        not isinstance(digest, str)
        or len(digest) != HASH_LENGTHS[hash_format]
        or not HEX_RE.fullmatch(digest)
    ):
        raise ComposeError(f"hash inválido em {meta_path} (hash-format {hash_format})")
    url = download.get("url")
    if not isinstance(url, str) or not url:
        raise ComposeError(f"download.url ausente em {meta_path}")
    if _has_space_or_control(url):
        raise ComposeError(f"download.url com espaço/controle em {meta_path}: {url!r}")
    try:
        parts = urlsplit(url)
        port = parts.port
    except ValueError as exc:
        raise ComposeError(f"download.url inválida em {meta_path}: {exc}") from exc
    if parts.scheme != "https":
        raise ComposeError(f"download.url precisa ser https em {meta_path}: {url!r}")
    host = parts.hostname or ""
    if parts.username is not None or parts.password is not None:
        raise ComposeError(
            f"download.url com usuário/senha não é permitida em {meta_path} (host {host})"
        )
    if host not in ALLOWED_HOSTS:
        raise ComposeError(
            f"download.url fora do host permitido ({', '.join(sorted(ALLOWED_HOSTS))}) "
            f"em {meta_path}: {host!r}"
        )
    if port not in (None, 443):
        raise ComposeError(f"download.url com porta não permitida em {meta_path}: {port}")
    if not parts.path or parts.path == "/":
        raise ComposeError(f"download.url sem caminho em {meta_path}")
    if parts.query or parts.fragment:
        raise ComposeError(f"download.url com query/fragment em {meta_path}")
    if not parts.path.lower().endswith(expected_ext):
        raise ComposeError(
            f"download.url precisa terminar em {expected_ext} em {meta_path}: {url!r}"
        )

    update = data.get("update")
    if not isinstance(update, dict):
        raise ComposeError(f"update ausente em {meta_path}")
    _reject_unknown_keys(update, ALLOWED_UPDATE_KEYS, "update", meta_path)
    modrinth = update.get("modrinth")
    if not isinstance(modrinth, dict):
        raise ComposeError(f"update.modrinth ausente em {meta_path}")
    _reject_unknown_keys(modrinth, ALLOWED_MODRINTH_KEYS, "update.modrinth", meta_path)
    for key in ("mod-id", "version"):
        value = modrinth.get(key)
        if not isinstance(value, str) or not value:
            raise ComposeError(f"update.modrinth.{key} ausente em {meta_path}")
    return filename, modrinth["mod-id"]


def collect_tree(root: Path, origin: str) -> dict[str, Path]:
    if root.is_symlink():
        raise ComposeError(f"symlink não permitido em {origin}")
    if not root.is_dir():
        raise ComposeError(f"{origin} não é um diretório")
    root_resolved = root.resolve()
    files: dict[str, Path] = {}
    for entry in sorted(root.iterdir(), key=lambda p: p.name):
        if entry.is_symlink():
            raise ComposeError(f"symlink não permitido em {origin}/{entry.name}")
        if not entry.is_dir():
            raise ComposeError(
                f"entrada não permitida em {origin}/{entry.name} "
                "(só mods/, config/, resourcepacks/, shaderpacks/)"
            )
        if entry.name not in ALLOWED_TOP:
            raise ComposeError(
                f"entrada não permitida em {origin}/{entry.name} "
                "(só mods/, config/, resourcepacks/, shaderpacks/)"
            )
        for dirpath, dirnames, filenames in os.walk(entry, followlinks=False):
            dirnames.sort()
            filenames.sort()
            for dirname in list(dirnames):
                path = Path(dirpath) / dirname
                if path.is_symlink():
                    rel = path.relative_to(root).as_posix()
                    raise ComposeError(f"symlink não permitido em {origin}/{rel}")
            for filename in filenames:
                path = Path(dirpath) / filename
                rel = path.relative_to(root).as_posix()
                if path.is_symlink():
                    raise ComposeError(f"symlink não permitido em {origin}/{rel}")
                try:
                    mode = path.lstat().st_mode
                except OSError as exc:
                    raise ComposeError(f"não consegui ler {origin}/{rel}: {exc}") from exc
                if not stat.S_ISREG(mode):
                    raise ComposeError(f"arquivo não regular em {origin}/{rel}")
                try:
                    resolved = path.resolve()
                except OSError as exc:
                    raise ComposeError(f"caminho inválido em {origin}/{rel}: {exc}") from exc
                if not resolved.is_relative_to(root_resolved):
                    raise ComposeError(f"caminho fora do módulo em {origin}/{rel}")
                files[rel] = path
    return files


def _load_pack_source(version_dir: Path) -> dict:
    if version_dir.is_symlink():
        raise ComposeError(f"symlink não permitido em {version_dir}")
    if not version_dir.is_dir():
        raise ComposeError(f"versão não é diretório: {version_dir}")
    pack_path = version_dir / "pack.toml"
    if pack_path.is_symlink():
        raise ComposeError(f"symlink não permitido em {pack_path}")
    pack = _read_toml(pack_path)
    pack_format = pack.get("pack-format")
    if not isinstance(pack_format, str) or not pack_format.startswith("packwiz:"):
        raise ComposeError(f"pack-format inválido em {pack_path}")
    versions = pack.get("versions")
    if not isinstance(versions, dict):
        raise ComposeError(f"[versions] ausente em {pack_path}")
    minecraft = versions.get("minecraft")
    if minecraft != version_dir.name:
        raise ComposeError(
            f"pack.toml de {version_dir.name} diz minecraft={minecraft!r}; "
            "a pasta versions/ precisa bater com a versão"
        )
    fabric = versions.get("fabric")
    if not isinstance(fabric, str) or not fabric:
        raise ComposeError(f"versão fabric ausente em {pack_path}")
    return pack


def _available_modules(version_dir: Path) -> tuple[set[str], list[str]]:
    modules_dir = version_dir / "modules"
    if modules_dir.is_symlink():
        raise ComposeError(f"symlink não permitido em {modules_dir}")
    if not modules_dir.exists():
        return set(), []
    if not modules_dir.is_dir():
        raise ComposeError(f"modules não é diretório: {modules_dir}")
    names: list[str] = []
    for entry in sorted(modules_dir.iterdir(), key=lambda p: p.name):
        if entry.is_symlink():
            raise ComposeError(f"symlink não permitido em modules/{entry.name}")
        if not entry.is_dir():
            raise ComposeError(f"entrada não permitida em modules/{entry.name}")
        if not MODULE_ID_RE.fullmatch(entry.name):
            raise ComposeError(f"id de módulo inválido: {entry.name!r}")
        names.append(entry.name)
    return set(names), names


def _compose_selection(
    version_dir: Path,
    selected: list[str],
    own_mods: dict[str, tuple[Path, str, str]] | None = None,
) -> dict[str, Path]:
    _load_pack_source(version_dir)
    core_dir = version_dir / "core"
    if core_dir.is_symlink() or not core_dir.is_dir():
        raise ComposeError(f"core/ ausente ou inválido em {version_dir}")
    available_set, _ = _available_modules(version_dir)
    for module_id in selected:
        if module_id not in available_set:
            raise ComposeError(f"módulo desconhecido: {module_id}")

    mapping: dict[str, Path] = {}
    origins: dict[str, str] = {}

    def add_tree(root: Path, origin: str) -> None:
        for rel, src in collect_tree(root, origin).items():
            if rel in mapping:
                raise ComposeError(
                    f"colisão de caminho {rel}: {origins[rel]} x {origin}/{rel}"
                )
            mapping[rel] = src
            origins[rel] = f"{origin}/{rel}"

    add_tree(core_dir, "core")
    modules_dir = version_dir / "modules"
    for module_id in selected:
        module_dir = modules_dir / module_id
        if module_dir.is_symlink():
            raise ComposeError(f"symlink não permitido em modules/{module_id}")
        if not module_dir.is_dir():
            raise ComposeError(f"módulo sem diretório: modules/{module_id}")
        add_tree(module_dir, f"modules/{module_id}")

    mapping_norm: dict[str, tuple[str, str]] = {}
    for rel in sorted(mapping):
        key = _fold_path(rel)
        if key in mapping_norm:
            _, other_origin = mapping_norm[key]
            raise ComposeError(
                f"colisão de caminho (caixa/Unicode) {rel}: {other_origin} x {origins[rel]}"
            )
        mapping_norm[key] = (rel, origins[rel])
    for key, (rel, origin) in mapping_norm.items():
        parts = key.split("/")
        for i in range(1, len(parts)):
            ancestor = "/".join(parts[:i])
            if ancestor in mapping_norm:
                raise ComposeError(
                    f"colisão de caminho (arquivo x pasta) {rel}: "
                    f"{mapping_norm[ancestor][1]} x {origin}"
                )

    dest_origins: dict[str, str] = {}
    mod_origins: dict[str, str] = {}
    for rel in sorted(mapping):
        origin = origins[rel]
        name = Path(rel).name
        folder, _, rest = rel.partition("/")
        if name.endswith(".pw.toml"):
            if folder not in METADATA_EXTENSIONS:
                raise ComposeError(
                    "metadado .pw.toml só é permitido em mods/, resourcepacks/ ou "
                    f"shaderpacks/: {origin}"
                )
            if "/" in rest:
                raise ComposeError(
                    f"{folder}/ aceita só arquivos no nível raiz (sem subpasta): {origin}"
                )
            filename, mod_id = validate_mod_toml(mapping[rel], folder)
            if mod_id in mod_origins:
                raise ComposeError(
                    f"projeto {mod_id} repetido: {mod_origins[mod_id]} x {origin}"
                )
            mod_origins[mod_id] = origin
            target = f"{folder}/{filename}"
            target_norm = _fold_path(target)
            if target_norm in dest_origins:
                raise ComposeError(
                    f"arquivo {target} repetido: {dest_origins[target_norm]} x {origin}"
                )
            if target_norm in mapping_norm:
                _, other_origin = mapping_norm[target_norm]
                raise ComposeError(
                    f"colisão de destino {target}: {other_origin} x {origin}"
                )
            prefix = target_norm + "/"
            for other_key in sorted(mapping_norm):
                if other_key.startswith(prefix):
                    _, other_origin = mapping_norm[other_key]
                    raise ComposeError(
                        f"colisão de destino {target}: {other_origin} x {origin}"
                    )
            dest_origins[target_norm] = origin
        elif folder in {"mods", "shaderpacks"}:
            raise ComposeError(f"arquivo em {folder}/ precisa ser .pw.toml: {origin}")
        elif name.endswith(".jar"):
            raise ComposeError(f"arquivo .jar não é permitido fora de mods/: {origin}")

    own_targets: dict[str, Path] = {}
    own_target_norm: dict[str, str] = {}
    for mod_id in sorted(own_mods or {}):
        jar_path, filename, mc_version = own_mods[mod_id]
        if mc_version != version_dir.name:
            continue
        rel = f"mods/{filename}"
        target_norm = _fold_path(rel)
        origin = f"mods/{mod_id}"
        if target_norm in own_target_norm:
            raise ComposeError(
                f"colisão de destino {rel}: {own_target_norm[target_norm]} x {origin}"
            )
        if False and target_norm in dest_origins:
            raise ComposeError(f"colisão de destino {rel}: {dest_origins[target_norm]} x {origin}")
        if target_norm in mapping_norm:
            _, other_origin = mapping_norm[target_norm]
            raise ComposeError(f"colisão de destino {rel}: {other_origin} x {origin}")
        prefix = target_norm + "/"
        for other_key in sorted(mapping_norm):
            if other_key.startswith(prefix):
                _, other_origin = mapping_norm[other_key]
                raise ComposeError(f"colisão de destino {rel}: {other_origin} x {origin}")
        parts = target_norm.split("/")
        for i in range(1, len(parts)):
            ancestor = "/".join(parts[:i])
            if ancestor in mapping_norm:
                _, other_origin = mapping_norm[ancestor]
                raise ComposeError(f"colisão de destino {rel}: {other_origin} x {origin}")
        own_targets[rel] = jar_path
        own_target_norm[target_norm] = origin

    result = {rel: mapping[rel] for rel in sorted(mapping)}
    for rel in sorted(own_targets):
        result[rel] = own_targets[rel]
    return result


def compose_files(
    version_dir: Path,
    profile_name: str,
    own_mods: dict[str, tuple[Path, str, str]] | None = None,
) -> dict[str, Path]:
    _load_pack_source(version_dir)
    if not MODULE_ID_RE.fullmatch(profile_name):
        raise ComposeError(f"nome de perfil inválido: {profile_name!r}")
    profiles_dir = version_dir / "profiles"
    if profiles_dir.is_symlink():
        raise ComposeError(f"symlink não permitido em {profiles_dir}")
    profile_path = profiles_dir / f"{profile_name}.toml"
    if profile_path.is_symlink():
        raise ComposeError(f"symlink não permitido em {profile_path}")
    if not profile_path.is_file():
        raise ComposeError(f"perfil não encontrado: {profile_path}")
    available_set, _ = _available_modules(version_dir)
    selected = load_profile(profile_path, available_set)
    return _compose_selection(version_dir, selected, own_mods)


def compose_modules(
    version_dir: Path,
    module_ids: list[str],
    own_mods: dict[str, tuple[Path, str, str]] | None = None,
) -> dict[str, Path]:
    _load_pack_source(version_dir)
    available_set, _ = _available_modules(version_dir)
    seen: set[str] = set()
    for module_id in module_ids:
        if not MODULE_ID_RE.fullmatch(module_id):
            raise ComposeError(f"id de módulo inválido: {module_id!r}")
        if module_id in seen:
            raise ComposeError(f"módulo duplicado: {module_id}")
        if module_id not in available_set:
            raise ComposeError(f"módulo desconhecido: {module_id}")
        seen.add(module_id)
    return _compose_selection(version_dir, module_ids, own_mods)


def _discover_versions(repo_root: Path) -> list[Path]:
    versions_dir = repo_root / "versions"
    if versions_dir.is_symlink():
        raise ComposeError(f"symlink não permitido em {versions_dir}")
    if not versions_dir.is_dir():
        raise ComposeError(f"pasta versions/ ausente em {repo_root}")
    version_dirs: list[Path] = []
    for entry in sorted(versions_dir.iterdir(), key=lambda p: p.name):
        if entry.is_symlink():
            raise ComposeError(f"symlink não permitido em versions/{entry.name}")
        if not entry.is_dir():
            raise ComposeError(f"entrada não permitida em versions/{entry.name}")
        version_dirs.append(entry)
    if not version_dirs:
        raise ComposeError(f"nenhuma versão em {versions_dir}")
    return version_dirs


def _discover_profiles(version_dir: Path) -> list[Path]:
    profiles_dir = version_dir / "profiles"
    if profiles_dir.is_symlink():
        raise ComposeError(f"symlink não permitido em {profiles_dir}")
    if not profiles_dir.is_dir():
        raise ComposeError(f"profiles/ ausente em {version_dir}")
    profile_paths: list[Path] = []
    for entry in sorted(profiles_dir.iterdir(), key=lambda p: p.name):
        if entry.is_symlink():
            raise ComposeError(f"symlink não permitido em {entry}")
        if not entry.is_file():
            raise ComposeError(f"entrada não permitida em profiles/: {entry.name}")
        if not entry.name.endswith(".toml"):
            raise ComposeError(f"perfil precisa ser .toml: {entry.name}")
        profile_paths.append(entry)
    if not profile_paths:
        raise ComposeError(f"nenhum perfil em {profiles_dir}")
    return profile_paths


def _discover_own_mods(repo_root: Path) -> dict[str, Path]:
    mods_dir = repo_root / "mods"
    if mods_dir.is_symlink():
        raise ComposeError(f"symlink não permitido em {mods_dir}")
    if not mods_dir.exists():
        return {}
    if not mods_dir.is_dir():
        raise ComposeError(f"mods não é diretório: {mods_dir}")
    own_dirs: dict[str, Path] = {}
    for entry in sorted(mods_dir.iterdir(), key=lambda p: p.name):
        if entry.is_symlink():
            raise ComposeError(f"symlink não permitido em mods/{entry.name}")
        if not entry.is_dir():
            raise ComposeError(f"entrada não permitida em mods/{entry.name}")
        if not MODULE_ID_RE.fullmatch(entry.name):
            raise ComposeError(f"id de mod inválido em mods/{entry.name}")
        own_dirs[entry.name] = entry
    return own_dirs


def _read_gradle_property(path: Path, key: str) -> str:
    try:
        st_mode = path.lstat().st_mode
    except OSError as exc:
        raise ComposeError(f"não consegui ler {path}: {exc}") from exc
    if stat.S_ISLNK(st_mode):
        raise ComposeError(f"symlink não permitido em {path}")
    if not stat.S_ISREG(st_mode):
        raise ComposeError(f"{path} não é arquivo regular")
    try:
        text = path.read_text(encoding="utf-8")
    except UnicodeDecodeError as exc:
        raise ComposeError(f"{path} não é UTF-8: {exc}") from exc
    except OSError as exc:
        raise ComposeError(f"não consegui ler {path}: {exc}") from exc
    values: list[str] = []
    for line in text.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#") or "=" not in stripped:
            continue
        name, value = stripped.split("=", 1)
        if name.strip() == key:
            values.append(value.strip())
    if not values or any(value == "" for value in values):
        raise ComposeError(f"{key} ausente em {path}")
    if len(values) > 1:
        raise ComposeError(f"{key} duplicado em {path}")
    return values[0]


def validate_own_mod_jar(
    mod_id: str,
    jar_path: Path,
    expected_version: str | None = None,
) -> str:
    """Valida o jar próprio e devolve o filename dele no pack."""
    if not MODULE_ID_RE.fullmatch(mod_id):
        raise ComposeError(f"id de mod inválido: {mod_id!r}")
    path = Path(jar_path)
    try:
        st = path.lstat()
    except OSError as exc:
        raise ComposeError(f"jar próprio não encontrado: {path}") from exc
    if stat.S_ISLNK(st.st_mode):
        raise ComposeError(f"symlink não permitido como jar próprio: {path}")
    if not stat.S_ISREG(st.st_mode):
        raise ComposeError(f"jar próprio não é arquivo regular: {path}")
    if st.st_size > MAX_MOD_JAR_BYTES:
        raise ComposeError(f"jar próprio grande demais em {path}")
    name = path.name
    if "/" in name or "\\" in name or _has_space_or_control(name):
        raise ComposeError(f"nome de jar próprio inválido: {path}")
    if not name.endswith(".jar"):
        raise ComposeError(f"jar próprio precisa terminar em .jar: {path}")
    try:
        with zipfile.ZipFile(path) as zf:
            infos = zf.infolist()
            if len(infos) > MAX_MOD_JAR_ENTRIES:
                raise ComposeError(f"jar próprio tem entradas demais em {path}")
            meta_infos = [info for info in infos if info.filename == "fabric.mod.json"]
            if len(meta_infos) != 1:
                raise ComposeError(
                    f"jar próprio precisa ter exatamente um fabric.mod.json: {path}"
                )
            info = meta_infos[0]
            if info.file_size > MAX_MOD_METADATA_BYTES:
                raise ComposeError(f"fabric.mod.json grande demais em {path}")
            with zf.open(info) as fh:
                raw = fh.read(MAX_MOD_METADATA_BYTES + 1)
            if len(raw) > MAX_MOD_METADATA_BYTES:
                raise ComposeError(f"fabric.mod.json grande demais em {path}")
    except ComposeError:
        raise
    except (
        zipfile.BadZipFile,
        OSError,
        RuntimeError,
        EOFError,
        NotImplementedError,
        ValueError,
    ) as exc:
        raise ComposeError(f"jar próprio não é um zip válido: {path}") from exc
    try:
        metadata = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ComposeError(f"fabric.mod.json inválido em {path}: {exc}") from exc
    if not isinstance(metadata, dict):
        raise ComposeError(f"fabric.mod.json inválido em {path}: esperado objeto")
    mod_meta_id = metadata.get("id")
    if mod_meta_id != mod_id:
        raise ComposeError(
            f"id do fabric.mod.json não bate em {path}: "
            f"esperado {mod_id!r}, veio {mod_meta_id!r}"
        )
    version = metadata.get("version")
    if not isinstance(version, str) or not MOD_VERSION_RE.fullmatch(version):
        raise ComposeError(f"versão inválida em fabric.mod.json de {path}: {version!r}")
    if expected_version is not None and version != expected_version:
        raise ComposeError(
            f"versão do fabric.mod.json ({version!r}) não bate com mod_version "
            f"({expected_version!r}) em {path}"
        )
    expected = f"{mod_id}-{version}.jar"
    if name != expected:
        raise ComposeError(f"nome do jar próprio precisa ser {expected}: {path}")
    return expected


def parse_mod_jars(raw_args: list[str]) -> dict[str, Path]:
    jars: dict[str, Path] = {}
    for item in raw_args:
        if "=" not in item:
            raise ComposeError(f"--mod-jar precisa ser ID=CAMINHO: {item!r}")
        mod_id, raw_path = item.split("=", 1)
        if not MODULE_ID_RE.fullmatch(mod_id):
            raise ComposeError(f"id inválido em --mod-jar: {mod_id!r}")
        if not raw_path:
            raise ComposeError(f"caminho ausente em --mod-jar {mod_id!r}")
        if mod_id in jars:
            raise ComposeError(f"id repetido em --mod-jar: {mod_id}")
        jars[mod_id] = Path(raw_path)
    return jars


def _validated_own_mods(
    repo_root: Path,
    mod_jars: dict[str, Path] | None,
    version_names: set[str],
) -> dict[str, tuple[Path, str, str]]:
    own_dirs = _discover_own_mods(repo_root)
    provided = dict(mod_jars or {})
    unknown = sorted(set(provided) - set(own_dirs))
    if unknown:
        raise ComposeError(f"mod desconhecido em --mod-jar: {', '.join(unknown)}")
    missing = sorted(set(own_dirs) - set(provided))
    if missing:
        raise ComposeError(f"falta --mod-jar para mod próprio: {', '.join(missing)}")
    validated: dict[str, tuple[Path, str, str]] = {}
    for mod_id in sorted(own_dirs):
        gradle = own_dirs[mod_id] / "gradle.properties"
        mc_version = _read_gradle_property(gradle, "minecraft_version")
        mod_version = _read_gradle_property(gradle, "mod_version")
        filename = validate_own_mod_jar(mod_id, provided[mod_id], expected_version=mod_version)
        if mc_version not in version_names:
            raise ComposeError(
                f"mod {mod_id} tem alvo {mc_version} e não existe versions/{mc_version}"
            )
        validated[mod_id] = (Path(provided[mod_id]), filename, mc_version)
    return validated


def _validate_all_versions(
    versions: list[Path],
    own_mods: dict[str, tuple[Path, str, str]],
) -> list[str]:
    checks: list[str] = []
    for version_dir in versions:
        _load_pack_source(version_dir)
        _, module_ids = _available_modules(version_dir)
        compose_modules(version_dir, [], own_mods)
        checks.append(f"{version_dir.name}/core")
        for module_id in module_ids:
            compose_modules(version_dir, [module_id], own_mods)
            checks.append(f"{version_dir.name}/core+{module_id}")
        for profile_path in _discover_profiles(version_dir):
            compose_files(version_dir, profile_path.stem, own_mods)
            checks.append(f"{version_dir.name}/profile:{profile_path.stem}")
    return checks


def validate_all(repo_root: Path, mod_jars: dict[str, Path] | None = None) -> list[str]:
    """Valida core sozinho, core + cada módulo e cada perfil, sem rodar packwiz."""
    versions = _discover_versions(repo_root)
    version_names = {version_dir.name for version_dir in versions}
    own_mods = _validated_own_mods(repo_root, mod_jars, version_names)
    return _validate_all_versions(versions, own_mods)


def check_out_dir(repo_root: Path, out_root: Path) -> Path:
    if out_root.is_symlink():
        raise ComposeError(f"diretório de saída não pode ser symlink: {out_root}")
    resolved = out_root.resolve()
    root = repo_root.resolve()
    if resolved.parent != root or not OUT_DIR_RE.fullmatch(out_root.name):
        raise ComposeError(
            f"diretório de saída precisa ser _site* na raiz do repo: {out_root!r}"
        )
    if out_root.exists():
        if not out_root.is_dir():
            raise ComposeError(f"caminho de saída não é diretório: {out_root}")
        entries = list(out_root.iterdir())
        if entries and not (out_root / OUT_MARKER).is_file():
            raise ComposeError(
                f"diretório de saída existente sem marcador {OUT_MARKER}: {out_root}"
            )
    return resolved


def _sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _verify_built_pack(out_dir: Path, files: dict[str, Path]) -> None:
    index_path = out_dir / "index.toml"
    pack_path = out_dir / "pack.toml"
    index = _read_toml(index_path)
    entries = index.get("files")
    if not isinstance(entries, list):
        raise ComposeError(f"index.toml gerado sem [[files]] em {out_dir}")
    indexed: dict[str, dict] = {}
    for entry in entries:
        if not isinstance(entry, dict) or not isinstance(entry.get("file"), str):
            raise ComposeError(f"entrada inválida em index.toml de {out_dir}")
        if entry["file"] in indexed:
            raise ComposeError(f"entrada duplicada {entry['file']} em index.toml de {out_dir}")
        indexed[entry["file"]] = entry
    expected = set(files)
    if set(indexed) != expected:
        missing = sorted(expected - set(indexed))
        extra = sorted(set(indexed) - expected)
        raise ComposeError(
            f"index.toml gerado difere do composto em {out_dir}: "
            f"faltam {missing}; sobram {extra}"
        )
    for rel, entry in indexed.items():
        if rel.endswith(".pw.toml") and not entry.get("metafile"):
            raise ComposeError(f"entrada {rel} no index de {out_dir} sem metafile = true")
        hash_format = entry.get("hash-format", index.get("hash-format", "sha256"))
        if hash_format != "sha256":
            raise ComposeError(f"hash-format não suportado em {rel} de {out_dir}: {hash_format!r}")
        digest = entry.get("hash")
        try:
            file_digest = _sha256_file(out_dir / rel)
        except OSError as exc:
            raise ComposeError(f"não consegui ler {rel} gerado em {out_dir}: {exc}") from exc
        if not isinstance(digest, str) or digest.lower() != file_digest:
            raise ComposeError(
                f"hash de {rel} no index.toml não bate com o arquivo gerado em {out_dir}"
            )
    pack = _read_toml(pack_path)
    pack_index = pack.get("index")
    if not isinstance(pack_index, dict) or pack_index.get("file") != "index.toml":
        raise ComposeError(f"pack.toml gerado sem [index] file = index.toml em {out_dir}")
    digest = hashlib.sha256(index_path.read_bytes()).hexdigest()
    if str(pack_index.get("hash", "")).lower() != digest:
        raise ComposeError(f"hash do index em pack.toml não bate com index.toml em {out_dir}")
    if pack_index.get("hash-format") != "sha256":
        raise ComposeError(f"hash-format do index em pack.toml não é sha256 em {out_dir}")


def _build_files(version_dir: Path, files: dict[str, Path], out_dir: Path, packwiz: str) -> Path:
    packwiz_path = Path(packwiz).expanduser()
    if not packwiz_path.is_absolute():
        packwiz_path = (Path.cwd() / packwiz_path).resolve()
    else:
        packwiz_path = packwiz_path.resolve()
    if not packwiz_path.is_file() or not os.access(packwiz_path, os.X_OK):
        raise ComposeError(f"packwiz não encontrado ou sem execução: {packwiz}")
    if out_dir.is_symlink():
        raise ComposeError(f"diretório de saída não pode ser symlink: {out_dir}")
    if out_dir.exists():
        if not out_dir.is_dir():
            raise ComposeError(f"caminho de saída não é diretório: {out_dir}")
        if any(out_dir.iterdir()):
            raise ComposeError(f"diretório de saída já existe e não está vazio: {out_dir}")
    out_dir.mkdir(parents=True, exist_ok=True)
    out_resolved = out_dir.resolve()

    shutil.copyfile(version_dir / "pack.toml", out_dir / "pack.toml")
    for rel, src in files.items():
        dest = out_dir / rel
        if not dest.resolve().is_relative_to(out_resolved):
            raise ComposeError(f"destino fora do diretório de saída: {rel}")
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dest)
    (out_dir / "index.toml").write_text('hash-format = "sha256"\n', encoding="utf-8")

    try:
        proc = subprocess.run(
            [str(packwiz_path), "refresh"],
            cwd=out_dir,
            capture_output=True,
            text=True,
            timeout=120,
            check=False,
        )
    except subprocess.TimeoutExpired as exc:
        raise ComposeError(f"packwiz refresh expirou em {out_dir}") from exc
    except OSError as exc:
        raise ComposeError(f"não consegui rodar packwiz: {exc}") from exc
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout or "").strip()
        raise ComposeError(
            f"packwiz refresh falhou em {out_dir} (código {proc.returncode}): {detail}"
        )
    _verify_built_pack(out_dir, files)
    return out_dir


def build_profile(
    version_dir: Path,
    profile_name: str,
    out_dir: Path,
    packwiz: str,
    own_mods: dict[str, tuple[Path, str, str]] | None = None,
) -> Path:
    files = compose_files(version_dir, profile_name, own_mods)
    return _build_files(version_dir, files, out_dir, packwiz)


def build_modules(
    version_dir: Path,
    module_ids: list[str],
    out_dir: Path,
    packwiz: str,
    own_mods: dict[str, tuple[Path, str, str]] | None = None,
) -> Path:
    files = compose_modules(version_dir, module_ids, own_mods)
    return _build_files(version_dir, files, out_dir, packwiz)


def build_all(
    repo_root: Path,
    packwiz: str,
    out_root: Path,
    mod_jars: dict[str, Path] | None = None,
) -> list[Path]:
    output_root = check_out_dir(repo_root, out_root)
    versions = _discover_versions(repo_root)
    version_names = {version_dir.name for version_dir in versions}
    own_mods = _validated_own_mods(repo_root, mod_jars, version_names)
    _validate_all_versions(versions, own_mods)
    profiles: list[tuple[Path, str]] = []
    for version_dir in versions:
        for profile_path in _discover_profiles(version_dir):
            profiles.append((version_dir, profile_path.stem))

    # Contrato: core sozinho e core + cada módulo também precisam montar com packwiz.
    for version_dir in versions:
        _, module_ids = _available_modules(version_dir)
        selections: list[tuple[str, list[str]]] = [("core", [])]
        selections.extend((f"core+{module_id}", [module_id]) for module_id in module_ids)
        for label, module_ids_for_check in selections:
            with tempfile.TemporaryDirectory(prefix="oficina-check-") as tmp:
                build_modules(
                    version_dir,
                    module_ids_for_check,
                    Path(tmp) / label.replace("+", "-"),
                    packwiz,
                    own_mods,
                )

    root_resolved = repo_root.resolve()
    staging = Path(tempfile.mkdtemp(prefix=".oficina-site-", dir=root_resolved))
    try:
        for version_dir, profile_name in profiles:
            build_profile(
                version_dir,
                profile_name,
                staging / "v" / version_dir.name / profile_name,
                packwiz,
                own_mods,
            )
        (staging / OUT_MARKER).write_text("gerado por tools/compose.py\n", encoding="utf-8")
        if output_root.exists():
            shutil.rmtree(output_root)
        staging.rename(output_root)
    except BaseException:
        if staging.exists():
            shutil.rmtree(staging, ignore_errors=True)
        raise
    return [output_root / "v" / version_dir.name / profile_name for version_dir, profile_name in profiles]


def main(argv: list[str] | None = None, repo_root: Path | None = None) -> int:
    parser = argparse.ArgumentParser(prog="compose.py")
    subparsers = parser.add_subparsers(dest="command", required=True)
    build = subparsers.add_parser("build-all", help="monta todas as versões/perfis")
    build.add_argument("--packwiz", required=True, help="caminho do binário packwiz")
    build.add_argument("--out", required=True, help="diretório de saída do site")
    build.add_argument(
        "--mod-jar",
        action="append",
        default=[],
        metavar="ID=CAMINHO",
        help="jar de mod próprio (mods/<id>/) para incluir no pack",
    )
    args = parser.parse_args(argv)

    root = repo_root if repo_root is not None else Path(__file__).resolve().parents[1]
    try:
        mod_jars = parse_mod_jars(args.mod_jar)
        built = build_all(root, args.packwiz, Path(args.out), mod_jars=mod_jars)
    except ComposeError as exc:
        print(f"erro: {exc}", file=sys.stderr)
        return 2
    for path in built:
        print(path)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
