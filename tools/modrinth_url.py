"""Checagem de URL e handler de redirect da API do Modrinth (compartilhado).

Usado por `mrpack.py` e `modrinth_publish.py` para que a regra de URL aceita e o
handler de redirect não divirjam entre os dois scripts.
"""

from __future__ import annotations

import urllib.parse
import urllib.request

API_HOST = "api.modrinth.com"


def is_api_url(url: str) -> bool:
    if not isinstance(url, str):
        return False
    try:
        parts = urllib.parse.urlsplit(url)
        port = parts.port
    except ValueError:
        return False
    path = urllib.parse.unquote(parts.path)
    if "." in path.split("/") or ".." in path.split("/"):
        return False
    return (
        parts.scheme == "https"
        and parts.hostname == API_HOST
        and parts.username is None
        and parts.password is None
        and port in (None, 443)
        and (path == "/v2" or path.startswith("/v2/"))
        and not parts.query
        and not parts.fragment
    )


class ApiRedirectHandler(urllib.request.HTTPRedirectHandler):
    def __init__(self, error_type: type[Exception]) -> None:
        super().__init__()
        self._error_type = error_type

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        target = urllib.parse.urljoin(req.full_url, newurl)
        if not is_api_url(target):
            raise self._error_type(f"redirect para fora da API do Modrinth: {target!r}")
        return super().redirect_request(req, fp, code, msg, headers, target)


def build_api_opener(error_type: type[Exception]):
    return urllib.request.build_opener(ApiRedirectHandler(error_type))
