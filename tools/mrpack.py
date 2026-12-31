"""Gera o .mrpack determinístico do pack composto."""

from __future__ import annotations

import argparse
from pathlib import Path


class MrpackError(Exception):
    pass


def build_mrpack(site_root: Path, out_dir: Path, fetch_version, default_version: str, default_profile: str) -> Path:
    return out_dir / "not-generated.mrpack"


def main(argv: list[str] | None = None) -> int:
    return 0
