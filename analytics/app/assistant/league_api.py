"""Client for the Java API's projection and trade endpoints, which the assistant's tools wrap.

Responses are cached in memory for a short time so the several tool calls in one conversation share
one fetch. The Java API caches the upstream sources itself, so this cache only saves the hop
between the two services.
"""

from __future__ import annotations

import time
from typing import Any, Protocol

import httpx


class LeagueApiError(Exception):
    """A failure to show the model (and so the user) as-is."""


class LeagueData(Protocol):
    async def projection(self, league_id: str) -> dict[str, Any]: ...

    async def trades(self, league_id: str, roster_id: int) -> dict[str, Any]: ...


class HttpLeagueApi:
    def __init__(self, base_url: str, timeout_seconds: float, cache_seconds: int) -> None:
        self._client = httpx.AsyncClient(
            base_url=base_url,
            timeout=httpx.Timeout(timeout_seconds, connect=3.0),
            headers={"Accept": "application/json"},
        )
        self._cache_seconds = cache_seconds
        self._cache: dict[str, tuple[float, dict[str, Any]]] = {}

    async def projection(self, league_id: str) -> dict[str, Any]:
        return await self._get(f"/api/leagues/{league_id}/projection")

    async def trades(self, league_id: str, roster_id: int) -> dict[str, Any]:
        return await self._get(f"/api/leagues/{league_id}/trades", rosterId=roster_id)

    async def aclose(self) -> None:
        await self._client.aclose()

    async def _get(self, path: str, **params: Any) -> dict[str, Any]:
        key = path + "?" + "&".join(f"{k}={v}" for k, v in sorted(params.items()))
        now = time.monotonic()
        hit = self._cache.get(key)
        if hit and now - hit[0] < self._cache_seconds:
            return hit[1]
        try:
            response = await self._client.get(path, params=params or None)
        except httpx.HTTPError as e:
            raise LeagueApiError("The Dynasty Window API is unreachable right now.") from e
        if response.status_code >= 400:
            raise LeagueApiError(_problem_detail(response))
        body = response.json()
        self._cache[key] = (now, body)
        if len(self._cache) > 256:
            oldest = min(self._cache, key=lambda k: self._cache[k][0])
            del self._cache[oldest]
        return body


def _problem_detail(response: httpx.Response) -> str:
    try:
        problem = response.json()
        detail = problem.get("detail") or problem.get("title")
        if detail:
            return str(detail)
    except ValueError:
        pass
    return f"The Dynasty Window API returned {response.status_code}."
