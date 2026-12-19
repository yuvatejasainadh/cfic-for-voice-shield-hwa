"""Phase C R4 tests for audit logging of auth failures, admin denials, audio submissions, and WS tickets."""

from __future__ import annotations

import hashlib
import io
import struct
import uuid
import wave
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from fastapi.testclient import TestClient
from firebase_admin import auth as firebase_auth
from httpx import ASGITransport, AsyncClient

from app.core.config import settings
from app.db.database import get_db_session
from app.main import app


def _make_wav(duration_s: float = 0.5, sample_rate: int = 16000) -> bytes:
    buf = io.BytesIO()
    frames = int(duration_s * sample_rate)
    with wave.open(buf, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sample_rate)
        wf.writeframes(struct.pack("<" + "h" * frames, *([0] * frames)))
    return buf.getvalue()


def _make_user(uid: str, role: str = "user", status: str = "active") -> SimpleNamespace:
    now = datetime.now(timezone.utc)
    return SimpleNamespace(
        id=uuid.uuid4(),
        firebase_uid=uid,
        email=f"{uid}@example.com",
        full_name=uid.title(),
        role=role,
        account_status=status,
        created_at=now,
        updated_at=now,
    )


def _install_audit_env(monkeypatch, users_by_uid: dict[str, SimpleNamespace]):
    audit_events: list[dict] = []
    tickets: dict[str, dict] = {}
    db_opened = {"count": 0}
    token_map = {
        f"tok-{u.firebase_uid}": {"uid": u.firebase_uid, "email": u.email, "name": u.full_name}
        for u in users_by_uid.values()
    }
    users_by_id = {u.id: u for u in users_by_uid.values()}

    monkeypatch.setattr("app.core.firebase_auth.ensure_firebase_initialized", lambda: None)

    def fake_verify(id_token: str, check_revoked: bool = True):
        if id_token == "expired-secret-token":
            raise firebase_auth.ExpiredIdTokenError("expired", cause=None)
        if id_token == "revoked-secret-token":
            raise firebase_auth.RevokedIdTokenError("revoked")
        if id_token not in token_map:
            raise firebase_auth.InvalidIdTokenError("invalid")
        return token_map[id_token]

    monkeypatch.setattr(firebase_auth, "verify_id_token", fake_verify)

    async def fake_get_db():
        db_opened["count"] += 1
        yield object()

    async def fake_get_user_by_uid(session, firebase_uid: str):
        return users_by_uid.get(firebase_uid)

    async def fake_get_user_by_id(session, user_id: uuid.UUID):
        return users_by_id.get(user_id)

    async def fake_create_audit(session, user_id, action, resource_type="", resource_id="", metadata=None, request_id=""):
        audit_events.append(
            {
                "user_id": user_id,
                "action": action,
                "resource_type": resource_type,
                "resource_id": resource_id,
                "metadata": metadata or {},
                "request_id": request_id,
            }
        )
        return SimpleNamespace(id=uuid.uuid4())

    async def fake_create_report(session, user_id, session_id="", analysis_result=None, risk_level=""):
        return SimpleNamespace(id=uuid.uuid4())

    async def fake_create_ws_ticket(session, user_id: uuid.UUID, ttl_seconds: int = 60):
        raw = "raw-secret-ws-ticket-xyz"
        h = hashlib.sha256(raw.encode("utf-8")).hexdigest()
        tickets[h] = {
            "user_id": user_id,
            "expires_at": datetime.now(timezone.utc) + timedelta(seconds=ttl_seconds),
            "consumed_at": None,
        }
        return raw, ttl_seconds

    async def fake_consume_ws_ticket(session, raw_ticket: str):
        h = hashlib.sha256(raw_ticket.encode("utf-8")).hexdigest()
        rec = tickets.get(h)
        if rec is None or rec["consumed_at"] is not None or rec["expires_at"] <= datetime.now(timezone.utc):
            return None
        rec["consumed_at"] = datetime.now(timezone.utc)
        return rec["user_id"]

    app.dependency_overrides[get_db_session] = fake_get_db
    monkeypatch.setattr("app.core.firebase_auth.get_user_by_uid", fake_get_user_by_uid)
    monkeypatch.setattr("app.core.firebase_auth.get_user_by_id", fake_get_user_by_id)
    monkeypatch.setattr("app.core.firebase_auth.create_audit_log", fake_create_audit)
    monkeypatch.setattr("app.core.firebase_auth.create_report", fake_create_report)
    monkeypatch.setattr("app.core.firebase_auth.consume_ws_ticket", fake_consume_ws_ticket)
    monkeypatch.setattr("app.api.v1.routes.auth.create_audit_log", fake_create_audit)
    monkeypatch.setattr("app.api.v1.routes.auth.create_ws_ticket", fake_create_ws_ticket)
    return audit_events, db_opened


@pytest.fixture(autouse=True)
def _cleanup(monkeypatch):
    monkeypatch.setattr(settings, "api_key", "internal-audit-api-key")
    yield
    app.dependency_overrides.pop(get_db_session, None)


async def test_auth_failures_audited_without_leaking_tokens(monkeypatch):
    audit_events, _ = _install_audit_env(monkeypatch, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        r1 = await ac.get(
            "/api/v1/auth/me",
            headers={"Authorization": "Bearer expired-secret-token", "X-Request-ID": "req-auth-1"},
        )
        r2 = await ac.post(
            "/api/v1/detect",
            headers={
                "Authorization": "Bearer revoked-secret-token",
                "X-API-Key": "internal-audit-api-key",
                "X-Request-ID": "req-auth-2",
            },
            files={"file": ("s.wav", _make_wav(), "audio/wav")},
        )
    assert r1.status_code == 401
    assert r2.status_code == 401

    auth_failed = [e for e in audit_events if e["action"] == "AUTH_FAILED"]
    assert len(auth_failed) == 2
    assert auth_failed[0]["metadata"]["reason"] == "token_expired"
    assert auth_failed[0]["metadata"]["auth_type"] == "firebase"
    assert auth_failed[0]["request_id"] == "req-auth-1"
    assert auth_failed[1]["metadata"]["reason"] == "token_revoked"
    assert auth_failed[1]["request_id"] == "req-auth-2"

    serialized = str(audit_events)
    assert "expired-secret-token" not in serialized
    assert "revoked-secret-token" not in serialized
    assert "internal-audit-api-key" not in serialized


async def test_admin_authorization_denial_is_audited(monkeypatch):
    alice = _make_user("alice", role="user")
    audit_events, _ = _install_audit_env(monkeypatch, {"alice": alice})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.get(
            "/api/v1/admin/users",
            headers={"Authorization": "Bearer tok-alice", "X-Request-ID": "req-adm-deny"},
        )
    assert resp.status_code == 403
    denied = [e for e in audit_events if e["action"] == "ADMIN_ACCESS_DENIED"]
    assert len(denied) == 1
    assert denied[0]["user_id"] == alice.id
    assert denied[0]["resource_id"] == "/api/v1/admin/users"
    assert denied[0]["metadata"]["reason"] == "insufficient_role"
    assert denied[0]["metadata"]["auth_type"] == "firebase"
    assert denied[0]["request_id"] == "req-adm-deny"


async def test_audio_submission_audited_for_firebase_and_skipped_for_api_key(monkeypatch):
    alice = _make_user("alice", role="user")
    audit_events, db_opened = _install_audit_env(monkeypatch, {"alice": alice})
    mock_pella = AsyncMock(return_value={"status": "success", "prediction": "GENUINE", "score": 0.9})

    with patch("app.services.deepfake_service.deepfake_service.pella_client.predict", mock_pella):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
            r_api = await ac.post(
                "/api/v1/detect",
                headers={"X-API-Key": "internal-audit-api-key"},
                files={"file": ("s.wav", _make_wav(), "audio/wav")},
            )
            assert r_api.status_code == 200
            assert db_opened["count"] == 0
            assert len(audit_events) == 0

            r_fb = await ac.post(
                "/api/v1/detect",
                headers={"Authorization": "Bearer tok-alice", "X-Request-ID": "req-sub-1"},
                files={"file": ("s.wav", _make_wav(), "audio/wav")},
            )
            assert r_fb.status_code == 200

    submissions = [e for e in audit_events if e["action"] == "AUDIO_ANALYSIS_SUBMITTED"]
    assert len(submissions) == 1
    assert submissions[0]["user_id"] == alice.id
    assert submissions[0]["resource_type"] == "report"
    assert submissions[0]["metadata"]["task"] == "deepfake_detection"
    assert submissions[0]["metadata"]["auth_type"] == "firebase"
    assert submissions[0]["request_id"] == "req-sub-1"


async def test_ws_ticket_creation_and_consumption_audited_without_leaking_ticket(monkeypatch):
    alice = _make_user("alice", role="user")
    audit_events, _ = _install_audit_env(monkeypatch, {"alice": alice})

    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        t_resp = await ac.post(
            "/api/v1/auth/ws-ticket",
            headers={"Authorization": "Bearer tok-alice", "X-Request-ID": "req-tkt-1"},
        )
    assert t_resp.status_code == 200
    raw_ticket = t_resp.json()["ticket"]

    client = TestClient(app)
    with client.websocket_connect(f"/ws/analyze?ticket={raw_ticket}") as ws:
        ws.close()

    with pytest.raises(Exception):
        with client.websocket_connect(f"/ws/analyze?ticket={raw_ticket}"):
            pass

    actions = [e["action"] for e in audit_events]
    assert "WS_TICKET_CREATED" in actions
    assert "WS_TICKET_CONSUMED" in actions
    assert "WS_TICKET_CONSUMPTION_FAILED" in actions
    assert raw_ticket not in str(audit_events)


async def test_audit_write_failure_does_not_mask_401(monkeypatch):
    _install_audit_env(monkeypatch, {})

    async def boom(*args, **kwargs):
        raise RuntimeError("db down")

    monkeypatch.setattr("app.core.firebase_auth.create_audit_log", boom)
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.get("/api/v1/auth/me", headers={"Authorization": "Bearer bad-tok"})
    assert resp.status_code == 401
