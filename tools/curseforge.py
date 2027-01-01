"""Gera e publica o pack e os mods próprios no CurseForge (stdlib).

Subcomandos/uso:
    python3 tools/curseforge.py --repo . --site _site \
        --checkpoint-jar mods/checkpoint/build/libs/checkpoint-<versao>.jar \
        --simplebutbetter-jar mods/simplebutbetter/build/libs/simplebutbetter-<versao>.jar \
        --out-dir cfpack [--dry-run]

Credenciais (env): CURSEFORGE_TOKEN (upload, X-Api-Token) e CURSEFORGE_API_KEY
(Core API, x-api-key). Ver project/adr/0014-publicacao-no-curseforge.md.
"""

from __future__ import annotations

import argparse
import http.client
import json
import os
import re
import sys
import tomllib
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

MAX_API_BYTES = 4 * 1024 * 1024
MAX_UPLOAD_RESPONSE_BYTES = 1 * 1024 * 1024
USER_AGENT = "masterlxz-oficina-curseforge/1.0"
AUTHOR_BASE = "https://www.curseforge.com"
CORE_BASE = "https://api.curseforge.com"
FILE_RE = re.compile(r"^[A-Za-z0-9._+-]+$")
SLUG_RE = re.compile(r"^[a-z0-9][a-z0-9-]*$")
PACKAGE_KEY_RE = re.compile(r"^(mods|resourcepacks|shaderpacks)/[a-z0-9][a-z0-9-]*$")
HEX_RE = re.compile(r"^[0-9a-f]+$")
PROJECT_KEYS = ("modpack", "checkpoint", "simplebutbetter")
OWN_MODS = ("checkpoint", "simplebutbetter")
GAME_ID = 432
CLASS_IDS = {"modpack": 4471, "checkpoint": 6, "simplebutbetter": 6}
ZIP_DATE = (1980, 1, 1, 0, 0, 0)


class CurseforgeError(Exception):
    pass


class _RejectRedirects(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise AssertionError("curseforge.py não implementado")


def load_config(path: Path) -> dict:
    raise AssertionError("curseforge.py não implementado")


def resolve_game_versions(versions: list, types: list, selectors: list) -> list[int]:
    raise AssertionError("curseforge.py não implementado")


def build_pack(
    site_root: Path,
    config: dict,
    own_file_ids: dict,
    default_version: str,
    default_profile: str,
    out_dir: Path,
) -> Path:
    raise AssertionError("curseforge.py não implementado")


class AuthorApi:
    def __init__(self, token: str, base_url: str = AUTHOR_BASE, transport=None) -> None:
        raise AssertionError("curseforge.py não implementado")

    def get_game_versions(self) -> list:
        raise AssertionError("curseforge.py não implementado")

    def get_game_version_types(self) -> list:
        raise AssertionError("curseforge.py não implementado")

    def upload_file(self, project_id: int, metadata: dict, filename: str, content: bytes) -> int:
        raise AssertionError("curseforge.py não implementado")


class CoreApi:
    def __init__(self, api_key: str, base_url: str = CORE_BASE, transport=None) -> None:
        raise AssertionError("curseforge.py não implementado")

    def get_project(self, project_id: int) -> dict:
        raise AssertionError("curseforge.py não implementado")

    def get_file(self, project_id: int, file_id: int) -> dict:
        raise AssertionError("curseforge.py não implementado")

    def list_files(self, project_id: int) -> list:
        raise AssertionError("curseforge.py não implementado")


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
    raise AssertionError("curseforge.py não implementado")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="curseforge.py")
    parser.add_argument("--repo", default=".")
    parser.add_argument("--site", required=True)
    parser.add_argument("--checkpoint-jar", required=True)
    parser.add_argument("--simplebutbetter-jar", required=True)
    parser.add_argument("--out-dir", required=True)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)
    raise AssertionError("curseforge.py não implementado")


if __name__ == "__main__":
    raise SystemExit(main())
