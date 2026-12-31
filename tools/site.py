"""Gera a página oficial da oficina no diretório já composto (ex.: _site)."""

from __future__ import annotations

import argparse
from pathlib import Path


class SiteError(Exception):
    pass


def build_site(repo_root: Path, site_root: Path, assets_dir: Path | None = None) -> None:
    return None


def main(argv: list[str] | None = None, repo_root: Path | None = None) -> int:
    parser = argparse.ArgumentParser(prog="site.py")
    parser.add_argument("--repo", default=".", help="raiz do repositório")
    parser.add_argument("--site", required=True, help="diretório _site já composto")
    args = parser.parse_args(argv)
    build_site(Path(args.repo), Path(args.site))
    return 0
