"""Monta o pack do oficina a partir dos módulos e roda `packwiz refresh`.

Uso (da raiz do repo):
    python3 tools/compose.py build-all --packwiz <binario> --out _site

Regras de módulo (ver project/SPEC.md e project/adr/0001):
- `versions/<mc>/core/` é sempre incluído; `modules/<id>/` só com `mods/`, `config/`,
  `resourcepacks/`; perfil em `versions/<mc>/profiles/<perfil>.toml` lista `modules = [...]`.
- Módulo não depende de módulo; colisão de caminho (inclusive com o core) falha.
- `mods/` só aceita `*.pw.toml`; `[option]` é proibido; URL só `https` em `cdn.modrinth.com`;
  hash sha1/sha256/sha512 válido; `update.modrinth` obrigatório.
"""

from __future__ import annotations

import argparse
import os
import re
import shutil
import stat
import subprocess
import sys
import tomllib
from pathlib import Path
from urllib.parse import urlsplit

MODULE_ID_RE = re.compile(r"^[a-z][a-z0-9-]*$")
ALLOWED_HOSTS = frozenset({"cdn.modrinth.com"})
ALLOWED_SIDES = frozenset({"client", "server", "both"})
HASH_LENGTHS = {"sha1": 40, "sha256": 64, "sha512": 128}
HEX_RE = re.compile(r"^[0-9a-fA-F]+$")
ALLOWED_TOP = frozenset({"mods", "config", "resourcepacks"})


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


def _require_str(data: dict, key: str, where: Path) -> str:
    value = data.get(key)
    if not isinstance(value, str) or not value:
        raise ComposeError(f"{key} ausente ou inválido em {where}")
    return value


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


def validate_mod_toml(meta_path: Path) -> str:
    data = _read_toml(meta_path)
    if _has_forbidden_option_key(data):
        raise ComposeError(f"bloco [option]/optional é proibido em {meta_path}")
    _require_str(data, "name", meta_path)
    filename = _require_str(data, "filename", meta_path)
    if "/" in filename or "\\" in filename or filename in {".", ".."} or "\x00" in filename:
        raise ComposeError(f"filename inválido em {meta_path}: {filename!r}")
    if not filename.endswith(".jar"):
        raise ComposeError(f"filename precisa terminar em .jar em {meta_path}: {filename!r}")
    side = data.get("side", "both")
    if side not in ALLOWED_SIDES:
        raise ComposeError(f"side inválido em {meta_path}: {side!r}")

    download = data.get("download")
    if not isinstance(download, dict):
        raise ComposeError(f"download ausente em {meta_path}")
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
    parts = urlsplit(url)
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
    if parts.port not in (None, 443):
        raise ComposeError(f"download.url com porta não permitida em {meta_path}: {parts.port}")
    if not parts.path or parts.path == "/":
        raise ComposeError(f"download.url sem caminho em {meta_path}")

    update = data.get("update")
    modrinth = update.get("modrinth") if isinstance(update, dict) else None
    if not isinstance(modrinth, dict):
        raise ComposeError(f"update.modrinth ausente em {meta_path}")
    for key in ("mod-id", "version"):
        value = modrinth.get(key)
        if not isinstance(value, str) or not value:
            raise ComposeError(f"update.modrinth.{key} ausente em {meta_path}")
    return filename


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
                "(só mods/, config/, resourcepacks/)"
            )
        if entry.name not in ALLOWED_TOP:
            raise ComposeError(
                f"entrada não permitida em {origin}/{entry.name} "
                "(só mods/, config/, resourcepacks/)"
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
    pack_path = version_dir / "pack.toml"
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


def compose_files(version_dir: Path, profile_name: str) -> dict[str, Path]:
    _load_pack_source(version_dir)
    core_dir = version_dir / "core"
    if core_dir.is_symlink() or not core_dir.is_dir():
        raise ComposeError(f"core/ ausente ou inválido em {version_dir}")

    modules_dir = version_dir / "modules"
    available: set[str] = set()
    if modules_dir.is_symlink():
        raise ComposeError(f"symlink não permitido em {modules_dir}")
    if modules_dir.is_dir():
        for entry in modules_dir.iterdir():
            if entry.is_dir():
                available.add(entry.name)

    profile_path = version_dir / "profiles" / f"{profile_name}.toml"
    if not profile_path.is_file():
        raise ComposeError(f"perfil não encontrado: {profile_path}")
    if not MODULE_ID_RE.fullmatch(profile_name):
        raise ComposeError(f"nome de perfil inválido: {profile_name!r}")
    selected = load_profile(profile_path, available)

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
    for module_id in selected:
        module_dir = modules_dir / module_id
        if module_dir.is_symlink():
            raise ComposeError(f"symlink não permitido em modules/{module_id}")
        if not module_dir.is_dir():
            raise ComposeError(f"módulo sem diretório: modules/{module_id}")
        add_tree(module_dir, f"modules/{module_id}")

    jar_origins: dict[str, str] = {}
    for rel in sorted(mapping):
        origin = origins[rel]
        if rel.startswith("mods/"):
            if not rel.endswith(".pw.toml"):
                raise ComposeError(
                    f"arquivo em mods/ precisa ser .pw.toml: {origin}"
                )
            filename = validate_mod_toml(mapping[rel])
            if filename in jar_origins:
                raise ComposeError(
                    f"arquivo de mod {filename} repetido: {jar_origins[filename]} x {origin}"
                )
            jar_origins[filename] = origin

    return {rel: mapping[rel] for rel in sorted(mapping)}


def _check_out_dir(out_root: Path) -> None:
    resolved = out_root.resolve()
    repo_root = Path(__file__).resolve().parents[1].resolve()
    home = Path.home().resolve()
    if resolved == Path("/") or resolved == home or resolved == repo_root or resolved in repo_root.parents:
        raise ComposeError(f"diretório de saída recusado: {resolved}")
    if out_root.is_symlink():
        raise ComposeError(f"diretório de saída não pode ser symlink: {out_root}")


def build_profile(version_dir: Path, profile_name: str, out_dir: Path, packwiz: str) -> Path:
    packwiz_path = Path(packwiz)
    if not packwiz_path.is_file() or not os.access(packwiz_path, os.X_OK):
        raise ComposeError(f"packwiz não encontrado ou sem execução: {packwiz}")
    files = compose_files(version_dir, profile_name)
    if out_dir.is_symlink():
        raise ComposeError(f"diretório de saída não pode ser symlink: {out_dir}")
    if out_dir.exists():
        shutil.rmtree(out_dir)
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
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout or "").strip()
        raise ComposeError(
            f"packwiz refresh falhou em {out_dir} (código {proc.returncode}): {detail}"
        )
    return out_dir


def build_all(repo_root: Path, packwiz: str, out_root: Path) -> list[Path]:
    _check_out_dir(out_root)
    versions_dir = repo_root / "versions"
    if not versions_dir.is_dir():
        raise ComposeError(f"pasta versions/ ausente em {repo_root}")
    version_dirs = sorted(
        [p for p in versions_dir.iterdir() if p.is_dir() and not p.is_symlink()],
        key=lambda p: p.name,
    )
    if not version_dirs:
        raise ComposeError(f"nenhuma versão em {versions_dir}")

    profiles: list[tuple[Path, str]] = []
    for version_dir in version_dirs:
        profiles_dir = version_dir / "profiles"
        if not profiles_dir.is_dir():
            raise ComposeError(f"profiles/ ausente em {version_dir}")
        profile_paths = sorted(profiles_dir.glob("*.toml"), key=lambda p: p.name)
        if not profile_paths:
            raise ComposeError(f"nenhum perfil em {profiles_dir}")
        for profile_path in profile_paths:
            profiles.append((version_dir, profile_path.stem))

    if out_root.exists():
        shutil.rmtree(out_root)
    built: list[Path] = []
    for version_dir, profile_name in profiles:
        out_dir = out_root / "v" / version_dir.name / profile_name
        built.append(build_profile(version_dir, profile_name, out_dir, packwiz))
    return built


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="compose.py")
    subparsers = parser.add_subparsers(dest="command", required=True)
    build = subparsers.add_parser("build-all", help="monta todas as versões/perfis")
    build.add_argument("--packwiz", required=True, help="caminho do binário packwiz")
    build.add_argument("--out", required=True, help="diretório de saída do site")
    args = parser.parse_args(argv)

    repo_root = Path(__file__).resolve().parents[1]
    try:
        built = build_all(repo_root, args.packwiz, Path(args.out))
    except ComposeError as exc:
        print(f"erro: {exc}", file=sys.stderr)
        return 2
    for path in built:
        print(path)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
