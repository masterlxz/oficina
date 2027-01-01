"""Checagem de URL, handler de redirect e retry da API do Modrinth (compartilhado).

Usado por `mrpack.py` e `modrinth_publish.py` para que a regra de URL aceita, o
handler de redirect e os parâmetros de retry não divirjam entre os dois scripts.
"""

from __future__ import annotations

import urllib.parse
import urllib.request
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime

API_HOST = "api.modrinth.com"
API_BASE = f"https://{API_HOST}/v2"
API_RETRY_ATTEMPTS = 3
API_RETRY_DELAY_SECONDS = 1.0
API_RETRY_AFTER_MAX_SECONDS = 10.0


def _header_value(headers, name: str):
    if headers is None:
        return None
    getter = getattr(headers, "get", None)
    if callable(getter):
        value = getter(name)
        if value is None:
            value = getter(name.lower())
        if value is not None:
            return value
    try:
        items = headers.items()
    except AttributeError:
        return None
    for key, value in items:
        if isinstance(key, str) and key.lower() == name.lower():
            return value
    return None


def _parse_retry_after(value, *, now=None) -> float | None:
    if not isinstance(value, str):
        return None
    text = value.strip()
    if not text:
        return None
    if text.isascii() and text.isdigit():
        digits = text.lstrip("0") or "0"
        if len(digits) > len(str(int(API_RETRY_AFTER_MAX_SECONDS))):
            return API_RETRY_AFTER_MAX_SECONDS
        seconds = int(digits)
        if seconds > API_RETRY_AFTER_MAX_SECONDS:
            return API_RETRY_AFTER_MAX_SECONDS
        return float(seconds)
    try:
        when = parsedate_to_datetime(text)
    except (TypeError, ValueError, IndexError, OverflowError):
        return None
    if when is None:
        return None
    if when.tzinfo is None:
        when = when.replace(tzinfo=timezone.utc)
    if now is None:
        now = datetime.now(timezone.utc)
    seconds = (when - now).total_seconds()
    if seconds <= 0:
        return 0.0
    return min(seconds, API_RETRY_AFTER_MAX_SECONDS)


def retry_delay_seconds(attempt: int, headers=None, *, now=None) -> float:
    """Espera antes da próxima tentativa: Retry-After válido (com teto) ou backoff."""
    retry_after = _parse_retry_after(_header_value(headers, "Retry-After"), now=now)
    if retry_after is not None:
        return retry_after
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
