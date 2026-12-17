from __future__ import annotations

import httpx

from app.providers.base import ProviderError

TRANSIENT_STATUS = {408, 409, 425, 429, 500, 502, 503, 504}


def check(resp: httpx.Response, provider: str) -> httpx.Response:
    if resp.status_code >= 400:
        # Never include request headers (they carry API keys) in errors.
        body = resp.text[:500]
        raise ProviderError(f"{provider} HTTP {resp.status_code}: {body}",
                            transient=resp.status_code in TRANSIENT_STATUS)
    return resp


def client(timeout: float = 120.0) -> httpx.Client:
    return httpx.Client(timeout=httpx.Timeout(timeout, connect=15.0), follow_redirects=True)


def wrap_network(exc: Exception, provider: str) -> ProviderError:
    return ProviderError(f"{provider} network error: {type(exc).__name__}", transient=True)
