"""Sliding-window rate limiters (in-memory and Redis-backed) for CFIC API Gateway."""

from __future__ import annotations

import hashlib
import logging
import time
import uuid
from collections import defaultdict
from threading import Lock
from typing import Any

from fastapi import Request, WebSocket

from app.core.config import settings
from app.core.errors import RateLimitExceededException

logger = logging.getLogger(__name__)

_DEV_ENVIRONMENTS = frozenset({"development", "dev", "test", "testing", "local"})


def hash_rate_limit_identifier(value: str | None) -> str:
    """Return a safe, irreversible SHA-256 fingerprint for rate-limit keys."""
    if not value:
        return "anonymous"
    return hashlib.sha256(value.strip().encode("utf-8", errors="ignore")).hexdigest()[:16]


class InMemoryRateLimiter:
    """Sliding-window in-memory rate limiter with bounded memory tracking."""

    def __init__(
        self,
        max_requests: int = 30,
        window_seconds: int = 60,
        max_tracked_clients: int = 10000,
    ):
        self.max_requests = max_requests
        self.window_seconds = window_seconds
        self.max_tracked_clients = max_tracked_clients
        self._requests: dict[str, list[float]] = defaultdict(list)
        self._lock = Lock()
        self._last_cleanup = time.time()

    def _cleanup_expired(self, now: float | None = None) -> None:
        """Evict clients with no timestamps in the active window to prevent memory leaks."""
        current_time = now if now is not None else time.time()
        window_start = current_time - self.window_seconds
        expired_keys = [
            k
            for k, timestamps in self._requests.items()
            if not timestamps or timestamps[-1] <= window_start
        ]
        for k in expired_keys:
            del self._requests[k]
        self._last_cleanup = current_time

    def check(self, key: str) -> tuple[bool, int, float]:
        """Check if request for given key is allowed.

        Returns:
            tuple[bool, int, float]: (allowed, remaining, retry_after_seconds)
        """
        now = time.time()
        window_start = now - self.window_seconds

        with self._lock:
            if (now - self._last_cleanup > 30.0) or (
                len(self._requests) > self.max_tracked_clients
            ):
                self._cleanup_expired(now)

            valid_timestamps = [t for t in self._requests[key] if t > window_start]

            if len(valid_timestamps) >= self.max_requests:
                earliest = valid_timestamps[0]
                retry_after = max(0.0, round(earliest + self.window_seconds - now, 2))
                self._requests[key] = valid_timestamps
                return False, 0, retry_after

            valid_timestamps.append(now)
            self._requests[key] = valid_timestamps
            remaining = self.max_requests - len(valid_timestamps)
            return True, remaining, 0.0

    def reset(self, key: str | None = None) -> None:
        """Reset the rate limiter state, useful for tests."""
        with self._lock:
            if key is not None:
                self._requests.pop(key, None)
            else:
                self._requests.clear()


class RedisRateLimiter:
    """Redis sorted-set sliding-window rate limiter with env-aware failure handling.

    - In non-development environments, Redis errors fail closed (HTTP 429) so rate
      limiting is never silently disabled.
    - In development/test environments, Redis errors fall back to the local
      InMemoryRateLimiter.
    """

    def __init__(
        self,
        redis_url: str,
        max_requests: int = 30,
        window_seconds: int = 60,
        namespace: str = "cfic_rl",
        redis_client: Any = None,
    ):
        self.redis_url = redis_url
        self.max_requests = max_requests
        self.window_seconds = window_seconds
        self.namespace = namespace
        self._client = redis_client
        self._fallback = InMemoryRateLimiter(
            max_requests=max_requests,
            window_seconds=window_seconds,
            max_tracked_clients=settings.rate_limit_max_tracked_clients,
        )

    def _get_client(self) -> Any:
        if self._client is None:
            import redis  # type: ignore[import-untyped]

            self._client = redis.from_url(
                self.redis_url,
                socket_connect_timeout=1.0,
                socket_timeout=1.0,
                decode_responses=True,
            )
        return self._client

    def _namespaced_key(self, key: str) -> str:
        return f"{self.namespace}:{key}"

    def check(self, key: str) -> tuple[bool, int, float]:
        now = time.time()
        window_start = now - self.window_seconds
        redis_key = self._namespaced_key(key)
        member = f"{now:.6f}:{uuid.uuid4().hex[:8]}"

        try:
            client = self._get_client()
            client.zremrangebyscore(redis_key, 0, window_start)
            current_count = int(client.zcard(redis_key))
            if current_count >= self.max_requests:
                oldest = client.zrange(redis_key, 0, 0, withscores=True)
                if oldest:
                    earliest_score = float(oldest[0][1])
                    retry_after = max(
                        0.0, round(earliest_score + self.window_seconds - now, 2)
                    )
                else:
                    retry_after = float(self.window_seconds)
                return False, 0, retry_after

            client.zadd(redis_key, {member: now})
            client.expire(redis_key, int(self.window_seconds) + 1)
            remaining = max(0, self.max_requests - (current_count + 1))
            return True, remaining, 0.0
        except Exception as exc:
            env = settings.environment.strip().lower()
            logger.warning(
                "redis_rate_limiter_error namespace=%s env=%s error=%s",
                self.namespace,
                env,
                type(exc).__name__,
            )
            if env not in _DEV_ENVIRONMENTS:
                return False, 0, 5.0
            return self._fallback.check(key)

    def reset(self, key: str | None = None) -> None:
        self._fallback.reset(key)
        try:
            client = self._get_client()
            if key is not None:
                client.delete(self._namespaced_key(key))
        except Exception:
            pass


def create_rate_limiter(
    max_requests: int,
    window_seconds: int,
    namespace: str = "cfic_rl",
) -> InMemoryRateLimiter | RedisRateLimiter:
    """Create a Redis-backed limiter when CFIC_REDIS_URL is configured, else in-memory."""
    redis_url = (settings.redis_url or "").strip()
    if redis_url:
        return RedisRateLimiter(
            redis_url=redis_url,
            max_requests=max_requests,
            window_seconds=window_seconds,
            namespace=namespace,
        )
    return InMemoryRateLimiter(
        max_requests=max_requests,
        window_seconds=window_seconds,
        max_tracked_clients=settings.rate_limit_max_tracked_clients,
    )


def build_rate_limit_key(
    connection: Request | WebSocket,
    scope: str,
    identity: str | None = None,
) -> str:
    """Build a safe, hashed rate-limit key without exposing raw secrets."""
    client_host = connection.client.host if connection.client else "unknown"
    ident_source = identity or connection.headers.get("Authorization") or connection.headers.get("X-API-Key") or client_host
    return f"{scope}:{hash_rate_limit_identifier(client_host)}:{hash_rate_limit_identifier(ident_source)}"


def enforce_rate_limit(
    limiter: InMemoryRateLimiter | RedisRateLimiter,
    request: Request,
    scope: str,
    identity: str | None = None,
) -> None:
    """Check rate limit for an HTTP request, raising HTTP 429 with Retry-After on breach."""
    rate_key = build_rate_limit_key(request, scope=scope, identity=identity)
    allowed, _remaining, retry_after = limiter.check(rate_key)
    if not allowed:
        raise RateLimitExceededException(retry_after=retry_after)


def check_ws_rate_limit(
    limiter: InMemoryRateLimiter | RedisRateLimiter,
    websocket: WebSocket,
    scope: str = "ws_upgrade",
) -> bool:
    """Check rate limit for a WebSocket upgrade handshake."""
    identity = websocket.query_params.get("ticket") or websocket.headers.get("Authorization") or websocket.headers.get("X-API-Key")
    rate_key = build_rate_limit_key(websocket, scope=scope, identity=identity)
    allowed, _remaining, _retry_after = limiter.check(rate_key)
    return allowed


# Shared per-group rate limiters
auth_rate_limiter = create_rate_limiter(
    max_requests=settings.auth_rate_limit_requests,
    window_seconds=settings.rate_limit_window_seconds,
    namespace="cfic_rl_auth",
)
reports_rate_limiter = create_rate_limiter(
    max_requests=settings.reports_rate_limit_requests,
    window_seconds=settings.rate_limit_window_seconds,
    namespace="cfic_rl_reports",
)
admin_rate_limiter = create_rate_limiter(
    max_requests=settings.admin_rate_limit_requests,
    window_seconds=settings.rate_limit_window_seconds,
    namespace="cfic_rl_admin",
)
ws_upgrade_rate_limiter = create_rate_limiter(
    max_requests=settings.ws_upgrade_rate_limit_requests,
    window_seconds=settings.rate_limit_window_seconds,
    namespace="cfic_rl_ws",
)
