"""Publica artefatos no Modrinth de forma idempotente."""

from __future__ import annotations


class PublishError(Exception):
    pass


class ModrinthApi:
    def __init__(self, token: str, base_url: str = "https://api.modrinth.com/v2", request=None) -> None:
        self.token = token
        self.base_url = base_url
        self._request = request


def publish_artifact(api, slug, version, title, mc_version, loaders, filename, content, changelog: str = "") -> str:
    return "skip"


def main(argv: list[str] | None = None) -> int:
    return 0
