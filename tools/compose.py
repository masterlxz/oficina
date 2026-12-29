"""Esqueleto do compositor (falha por asserção na primeira rodada vermelha)."""

from __future__ import annotations

import sys
from pathlib import Path

HASH_LENGTHS = {"sha1": 40, "sha256": 64, "sha512": 128}


class ComposeError(Exception):
    pass


def load_profile(profile_path: Path, available_modules: set[str]) -> list[str]:
    return []


def validate_mod_toml(meta_path: Path) -> str:
    return ""


def collect_tree(root: Path, origin: str) -> dict[str, Path]:
    return {}


def compose_files(version_dir: Path, profile_name: str) -> dict[str, Path]:
    return {}


def build_profile(version_dir: Path, profile_name: str, out_dir: Path, packwiz: str) -> Path:
    raise ComposeError("não implementado")


def build_all(repo_root: Path, packwiz: str, out_root: Path) -> list[Path]:
    return []


def main(argv: list[str] | None = None) -> int:
    print("compose ainda não implementado", file=sys.stderr)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
