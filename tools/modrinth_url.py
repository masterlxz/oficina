"""Checagem de URL, handler de redirect e retry da API do Modrinth (compartilhado).

Usado por `mrpack.py` e `modrinth_publish.py` para que a regra de URL aceita, o
handler de redirect e os parâmetros de retry não divirjam entre os dois scripts.
"""

from __future__ import annotations

import urllib.parse
import urllib.request

API_HOST = "api.modrinth.com"
API_BASE = f"https://{API_HOST}/v2"
API_RETRY_ATTEMPTS = 3
API_RETRY_DELAY_SECONDS = 1.0
API_RETRY_AFTER_MAX_SECONDS = 10.0


def retry_delay_seconds(attempt: int, headers=None, *, now=None) -> float:
    """Espera antes da próxima tentativa (esqueleto: ignora Retry-After)."""
    return API_RETRY_DELAY_SECONDS * (2 ** attempt)


def is_retryable_status(status: int) -> bool:
    return status == 429 or 500 <= status <= 599


def is_api_url(url: str) -> bool:
    if not isinstance(url, str):
        return False
    if not url.isascii() or any(ord(ch) <= 0x20 or ord(ch) == 0x7F for ch in url):
        return False
    if "?" in url or "#" in url or "\\" in url:
        return False
    try:
        parts = urllib.parse.urlsplit(url)
        port = parts.port
    except ValueError:
        return False
    # Os ids/slugs usados aqui não precisam de escape; recusar % evita que uma
    # segunda decodificação no servidor/proxy esconda . ou .. (ex.: %252e%252e).
    if "%" in parts.path:
        return False
    segments = parts.path.split("/")
    if "." in segments or ".." in segments:
        return False
    return (
        parts.scheme == "https"
        and parts.hostname == API_HOST
        and parts.username is None
        and parts.password is None
        and port in (None, 443)
        and (parts.path == "/v2" or parts.path.startswith("/v2/"))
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
