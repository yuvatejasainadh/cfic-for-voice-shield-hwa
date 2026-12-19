"""Phase B R4 tests for Redis sliding-window rate limiting, fallback, and endpoint coverage."""

from __future__ import annotations

import uuid
from datetime import datetime, timezone
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient
from firebase_admin import auth as firebase_auth
from httpx import ASGITransport, AsyncClient

from app.core.config import settings
from app.core.rate_limiter import (
    InMemoryRateLimiter,
    RedisRateLimiter,
    admin_rate_limiter,
    auth_rate_limiter,
    build_rate_limit_key,
    create_rate_limiter,
    hash_rate_limit_identifier,
    reports_rate_limiter,
    ws_upgrade_rate_limiter,
)
from app.db.database import get_db_session
from app.main import app


class _FakeRedisZSet:
    """Minimal in-memory fake Redis client implementing sorted-set commands used by RedisRateLimiter."""

    def __init__(self) -> None:
        self._data: dict[str, dict[str, float]] = {}

    def zremrangebyscore(self, key: str, min_score: float, max_score: float) -> int:
        bucket = self._data.get(key, {})
        to_del = [m for m, s in bucket.items() if min_score <= s <= max_score]
        for m in to_del:
            del bucket[m]
        return len(to_del)

    def zcard(self, key: str) -> int:
        return len(self._data.get(key, {}))

    def zrange(self, key: str, start: int, end: int, withscores: bool = False):
        items = sorted(self._data.get(key, {}).items(), key=lambda kv: kv[1])
        sliced = items[start : (None if end == -1 else end + 1)]
        return sliced if withscores else [k for k, _ in sliced]

    def zadd(self, key: str, mapping: dict[str, float]) -> int:
        bucket = self._data.setdefault(key, {})
        bucket.update(mapping)
        return len(mapping)

    def expire(self, key: str, ttl: int) -> bool:
        return True

    def delete(self, key: str) -> int:
        return 1 if self._data.pop(key, None) is not None else 0


class _BrokenRedis:
    def zremrangebyscore(self, *args, **kwargs):
        raise ConnectionError("redis unreachable")


def _install_mock_user_env(monkeypatch, role: str = "user"):
    now = datetime.now(timezone.utc)
    user = SimpleNamespace(
        id=uuid.uuid4(),
        firebase_uid="uid-rl",
        email="rl@example.com",
        full_name="RL User",
        role=role,
        account_status="active",
        created_at=now,
        updated_at=now,
    )
    monkeypatch.setattr("app.core.firebase_auth.ensure_firebase_initialized", lambda: None)
    monkeypatch.setattr(
        firebase_auth,
        "verify_id_token",
        lambda id_token, check_revoked=True: {
            "uid": user.firebase_uid,
            "email": user.email,
            "name": user.full_name,
        },
    )

    async def fake_get_db():
        yield object()

    async def fake_get_user(session, uid: str):
        return user

    async def fake_list_reports(session, user_id, limit=50, offset=0):
        return []

    async def fake_list_users(session, limit=100, offset=0):
        return [user]

    async def fake_create_ticket(session, user_id, ttl_seconds=60):
        return "raw-rl-ticket", ttl_seconds

    async def fake_audit(*args, **kwargs):
        return SimpleNamespace(id=uuid.uuid4())

    app.dependency_overrides[get_db_session] = fake_get_db
    monkeypatch.setattr("app.core.firebase_auth.get_user_by_uid", fake_get_user)
    monkeypatch.setattr("app.api.v1.routes.reports.list_reports_for_user", fake_list_reports)
    monkeypatch.setattr("app.api.v1.routes.admin.list_users", fake_list_users)
    monkeypatch.setattr("app.api.v1.routes.auth.create_ws_ticket", fake_create_ticket)
    monkeypatch.setattr("app.api.v1.routes.auth.create_audit_log", fake_audit)
    return user


@pytest.fixture(autouse=True)
def _reset_limiters(monkeypatch):
    for lim in (auth_rate_limiter, reports_rate_limiter, admin_rate_limiter, ws_upgrade_rate_limiter):
        lim.reset()
    monkeypatch.setattr(settings, "api_key", "rl-internal-api-key")
    yield
    app.dependency_overrides.pop(get_db_session, None)


def test_redis_sliding_window_allows_then_blocks():
    fake = _FakeRedisZSet()
    limiter = RedisRateLimiter(
        redis_url="redis://fake:6379/0",
        max_requests=2,
        window_seconds=60,
        redis_client=fake,
    )
    ok1, rem1, ra1 = limiter.check("client-a")
    ok2, rem2, ra2 = limiter.check("client-a")
    ok3, rem3, ra3 = limiter.check("client-a")
    assert (ok1, rem1, ra1) == (True, 1, 0.0)
    assert (ok2, rem2, ra2) == (True, 0, 0.0)
    assert ok3 is False and rem3 == 0 and ra3 >= 0.0


def test_create_rate_limiter_selects_backend_from_config(monkeypatch):
    monkeypatch.setattr(settings, "redis_url", "")
    assert isinstance(create_rate_limiter(10, 60), InMemoryRateLimiter)

    monkeypatch.setattr(settings, "redis_url", "redis://localhost:6379/0")
    assert isinstance(create_rate_limiter(10, 60), RedisRateLimiter)


def test_redis_failure_falls_back_in_dev_and_fails_closed_in_production(monkeypatch):
    limiter = RedisRateLimiter(
        redis_url="redis://broken:6379/0",
        max_requests=1,
        window_seconds=60,
        redis_client=_BrokenRedis(),
    )
    monkeypatch.setattr(settings, "environment", "development")
    ok_dev1, _, _ = limiter.check("k1")
    ok_dev2, _, _ = limiter.check("k1")
    assert ok_dev1 is True
    assert ok_dev2 is False

    monkeypatch.setattr(settings, "environment", "production")
    ok_prod, rem_prod, retry_prod = limiter.check("k2")
    assert ok_prod is False
    assert rem_prod == 0
    assert retry_prod > 0


def test_rate_limit_identifiers_are_hashed_never_raw():
    secret_token = "Bearer super-secret-firebase-jwt"
    secret_key = "super-secret-api-key"
    req = SimpleNamespace(
        client=SimpleNamespace(host="203.0.113.10"),
        headers={"Authorization": secret_token, "X-API-Key": secret_key},
    )
    key = build_rate_limit_key(req, scope="auth")
    assert secret_token not in key
    assert secret_key not in key
    assert "203.0.113.10" not in key
    assert hash_rate_limit_identifier(secret_token) in key


async def test_auth_and_ws_ticket_endpoints_return_429_with_retry_after(monkeypatch):
    _install_mock_user_env(monkeypatch, role="user")
    monkeypatch.setattr(auth_rate_limiter, "max_requests", 2)
    headers = {"Authorization": "Bearer valid-tok"}
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        r1 = await ac.get("/api/v1/auth/me", headers=headers)
        r2 = await ac.post("/api/v1/auth/ws-ticket", headers=headers)
        r3 = await ac.post("/api/v1/auth/ws-ticket", headers=headers)
    assert r1.status_code == 200
    assert r2.status_code == 200
    assert r3.status_code == 429
    assert "Retry-After" in r3.headers


async def test_reports_and_admin_endpoints_return_429_with_retry_after(monkeypatch):
    _install_mock_user_env(monkeypatch, role="admin")
    monkeypatch.setattr(reports_rate_limiter, "max_requests", 1)
    monkeypatch.setattr(admin_rate_limiter, "max_requests", 1)
    headers = {"Authorization": "Bearer valid-tok"}
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        assert (await ac.get("/api/v1/reports", headers=headers)).status_code == 200
        rr = await ac.get("/api/v1/reports", headers=headers)
        assert rr.status_code == 429
        assert "Retry-After" in rr.headers

        assert (await ac.get("/api/v1/admin/users", headers=headers)).status_code == 200
        ra = await ac.get("/api/v1/admin/users", headers=headers)
        assert ra.status_code == 429
        assert "Retry-After" in ra.headers


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
def test_ws_upgrade_rate_limit_blocks_excess_connections(endpoint: str, monkeypatch):
    monkeypatch.setattr(ws_upgrade_rate_limiter, "max_requests", 1)
    client = TestClient(app)
    with client.websocket_connect(endpoint, headers={"X-API-Key": "rl-internal-api-key"}) as ws:
        ws.close()

    with pytest.raises(Exception):
        with client.websocket_connect(endpoint, headers={"X-API-Key": "rl-internal-api-key"}):
            pass
