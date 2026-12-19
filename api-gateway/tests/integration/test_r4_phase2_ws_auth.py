"""Phase 2 R4 tests for WebSocket single-use ticket authentication, redaction, and ownership."""

from __future__ import annotations

import hashlib
import logging
import struct
import uuid
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from fastapi.testclient import TestClient

from app.api.routes import ws_unified
from app.core.config import settings
from app.db.database import get_db_session
from app.main import app
from app.schemas.v1_endpoints import DeepfakeDetectionResult
from app.services.streaming_session import session_manager


def _pcm_bytes(duration_s: float = 0.5, sample_rate: int = 16000) -> bytes:
    frames = int(round(duration_s * sample_rate))
    return struct.pack(f"<{frames}h", *([0] * frames))


def _hash_ticket(raw: str) -> str:
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def _install_fake_ws_db(monkeypatch, users: dict[uuid.UUID, SimpleNamespace], tickets: dict[str, dict]):
    """In-memory DB harness matching consume_ws_ticket / get_user_by_id / create_report contracts."""
    saved_reports: list[dict] = []
    db_opened = {"count": 0}

    async def fake_get_db():
        db_opened["count"] += 1
        yield object()

    async def fake_consume(session, raw_ticket: str):
        ticket_hash = _hash_ticket(raw_ticket)
        rec = tickets.get(ticket_hash)
        if rec is None:
            return None
        if rec["consumed_at"] is not None:
            return None
        if rec["expires_at"] <= datetime.now(timezone.utc):
            return None
        rec["consumed_at"] = datetime.now(timezone.utc)
        return rec["user_id"]

    async def fake_get_user_by_id(session, user_id: uuid.UUID):
        return users.get(user_id)

    async def fake_create_report(session, user_id, session_id="", analysis_result=None, risk_level=""):
        report_id = uuid.uuid4()
        saved_reports.append(
            {
                "id": report_id,
                "user_id": user_id,
                "session_id": session_id,
                "analysis_result": analysis_result,
                "risk_level": risk_level,
            }
        )
        return SimpleNamespace(id=report_id)

    app.dependency_overrides[get_db_session] = fake_get_db
    monkeypatch.setattr("app.core.firebase_auth.consume_ws_ticket", fake_consume)
    monkeypatch.setattr("app.core.firebase_auth.get_user_by_id", fake_get_user_by_id)
    monkeypatch.setattr("app.core.firebase_auth.create_report", fake_create_report)
    return saved_reports, db_opened


def _make_ticket(tickets: dict[str, dict], raw_ticket: str, user_id: uuid.UUID, ttl_seconds: int = 60) -> str:
    tickets[_hash_ticket(raw_ticket)] = {
        "user_id": user_id,
        "expires_at": datetime.now(timezone.utc) + timedelta(seconds=ttl_seconds),
        "consumed_at": None,
    }
    return raw_ticket


@pytest.fixture(autouse=True)
def _setup_env(monkeypatch):
    monkeypatch.setattr(settings, "api_key", "ws-internal-secret-key")
    yield
    app.dependency_overrides.pop(get_db_session, None)


def _mock_user(uid: str = "uid-alice", role: str = "user", status: str = "active") -> SimpleNamespace:
    return SimpleNamespace(
        id=uuid.uuid4(),
        firebase_uid=uid,
        email=f"{uid}@example.com",
        full_name=uid,
        role=role,
        account_status=status,
    )


def test_ws_unified_valid_ticket_authenticates_persists_report_and_ignores_spoofed_owner(monkeypatch, caplog):
    alice = _mock_user("uid-alice")
    bob = _mock_user("uid-bob")
    tickets: dict[str, dict] = {}
    raw_ticket = _make_ticket(tickets, "secret-ticket-value-alice-001", alice.id)
    saved_reports, db_opened = _install_fake_ws_db(monkeypatch, {alice.id: alice, bob.id: bob}, tickets)

    mock_df = AsyncMock(return_value=DeepfakeDetectionResult(label="GENUINE", confidence=0.95, is_deepfake=False))
    client = TestClient(app)

    with caplog.at_level(logging.INFO):
        with patch("app.api.routes.ws_unified.deepfake_service.detect", mock_df):
            with client.websocket_connect(f"/ws/analyze?ticket={raw_ticket}") as ws:
                ws.send_json({
                    "type": "start",
                    "mode": "deepfake_detection",
                    "session_id": "sess-ticket-1",
                    "audio_format": "pcm_s16le",
                    "sample_rate": 16000,
                    "channels": 1,
                    # Attempted spoofing must be ignored
                    "user_id": str(bob.id),
                    "owner_user_id": str(bob.id),
                })
                started = ws.receive_json()
                assert started["type"] == "session_started"
                ws.send_bytes(_pcm_bytes(0.5))
                ws.send_json({"type": "end"})

                events = []
                while True:
                    evt = ws.receive_json()
                    events.append(evt)
                    if evt["type"] == "final_result":
                        break

    final_evt = events[-1]
    assert final_evt["status"] == "completed"
    assert "report_id" in final_evt
    assert db_opened["count"] >= 1
    assert len(saved_reports) == 1
    assert saved_reports[0]["user_id"] == alice.id
    assert saved_reports[0]["session_id"] == "sess-ticket-1"
    assert raw_ticket not in caplog.text


def test_ws_v1_valid_ticket_authenticates_and_persists_report(monkeypatch, caplog):
    alice = _mock_user("uid-alice-v1")
    tickets: dict[str, dict] = {}
    raw_ticket = _make_ticket(tickets, "secret-ticket-v1-001", alice.id)
    saved_reports, _ = _install_fake_ws_db(monkeypatch, {alice.id: alice}, tickets)

    mock_inf = AsyncMock(
        return_value={
            "status": "success",
            "final_outcome": "GENUINE",
            "spoof": {"label": "genuine", "is_spoof": False, "confidence": 0.94, "status": "success"},
            "lid": {"language": "en", "confidence": 0.99, "status": "success"},
            "asr": {"transcript": "hi", "status": "success"},
            "rias": {"risk_level": "low", "status": "success"},
            "chunk_index": 0,
        }
    )
    client = TestClient(app)

    with caplog.at_level(logging.INFO):
        with patch("app.services.streaming_session.cfic_client.run_inference", mock_inf):
            with client.websocket_connect(f"/ws/v1/analyze?ticket={raw_ticket}") as ws:
                ws.send_json({
                    "type": "start",
                    "session_id": "sess-v1-ticket-1",
                    "audio_format": "pcm_s16le",
                    "sample_rate": 16000,
                    "channels": 1,
                    "window_duration": 5,
                })
                ready = ws.receive_json()
                assert ready["type"] == "ready"
                ws.send_bytes(_pcm_bytes(0.5))
                ws.send_json({"type": "end"})

                while True:
                    evt = ws.receive_json()
                    if evt["type"] == "completed":
                        completion = evt
                        break

    assert "report_id" in completion
    assert len(saved_reports) == 1
    assert saved_reports[0]["user_id"] == alice.id
    assert raw_ticket not in caplog.text


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
def test_ws_reused_ticket_rejected_and_redacted(endpoint: str, monkeypatch, caplog):
    alice = _mock_user("uid-replay")
    tickets: dict[str, dict] = {}
    raw_ticket = _make_ticket(tickets, "secret-replay-ticket-999", alice.id)
    _install_fake_ws_db(monkeypatch, {alice.id: alice}, tickets)
    client = TestClient(app)

    with caplog.at_level(logging.INFO):
        with client.websocket_connect(f"{endpoint}?ticket={raw_ticket}") as ws:
            ws.close()

        with pytest.raises(Exception):
            with client.websocket_connect(f"{endpoint}?ticket={raw_ticket}"):
                pass

    assert raw_ticket not in caplog.text
    assert "[REDACTED]" in caplog.text


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
def test_ws_expired_and_invalid_tickets_rejected_even_with_valid_api_key(endpoint: str, monkeypatch, caplog):
    alice = _mock_user("uid-exp")
    tickets: dict[str, dict] = {}
    expired_ticket = _make_ticket(tickets, "secret-expired-ticket-123", alice.id, ttl_seconds=-10)
    _install_fake_ws_db(monkeypatch, {alice.id: alice}, tickets)
    client = TestClient(app)

    with caplog.at_level(logging.INFO):
        for bad in (expired_ticket, "secret-bogus-ticket-456", ""):
            with pytest.raises(Exception):
                with client.websocket_connect(
                    f"{endpoint}?ticket={bad}",
                    headers={"X-API-Key": "ws-internal-secret-key"},
                ):
                    pass

    assert expired_ticket not in caplog.text
    assert "secret-bogus-ticket-456" not in caplog.text
    assert "ws-internal-secret-key" not in caplog.text


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
@pytest.mark.parametrize("param", ["api_key", "x-api-key", "x_api_key", "apikey"])
def test_ws_raw_api_key_in_query_param_rejected_even_with_valid_ticket(
    endpoint: str, param: str, monkeypatch, caplog
):
    alice = _mock_user("uid-qp")
    tickets: dict[str, dict] = {}
    valid_ticket = _make_ticket(tickets, "secret-valid-ticket-qp", alice.id)
    _install_fake_ws_db(monkeypatch, {alice.id: alice}, tickets)
    client = TestClient(app)

    with caplog.at_level(logging.INFO):
        with pytest.raises(Exception):
            with client.websocket_connect(
                f"{endpoint}?ticket={valid_ticket}&{param}=ws-internal-secret-key"
            ):
                pass

    assert valid_ticket not in caplog.text
    assert "ws-internal-secret-key" not in caplog.text


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
def test_ws_disabled_user_ticket_rejected(endpoint: str, monkeypatch):
    disabled = _mock_user("uid-disabled", status="disabled")
    tickets: dict[str, dict] = {}
    raw_ticket = _make_ticket(tickets, "secret-disabled-ticket", disabled.id)
    _install_fake_ws_db(monkeypatch, {disabled.id: disabled}, tickets)
    client = TestClient(app)

    with pytest.raises(Exception):
        with client.websocket_connect(f"{endpoint}?ticket={raw_ticket}"):
            pass


def test_ws_unified_session_ownership_conflict_blocks_other_user(monkeypatch):
    alice = _mock_user("uid-owner")
    bob = _mock_user("uid-intruder")
    tickets: dict[str, dict] = {}
    t_alice = _make_ticket(tickets, "secret-owner-ticket-1", alice.id)
    t_bob = _make_ticket(tickets, "secret-intruder-ticket-2", bob.id)
    _install_fake_ws_db(monkeypatch, {alice.id: alice, bob.id: bob}, tickets)
    client = TestClient(app)

    with client.websocket_connect(f"/ws/analyze?ticket={t_alice}") as ws_a:
        ws_a.send_json({"type": "start", "mode": "deepfake_detection", "session_id": "owned-sess-1"})
        assert ws_a.receive_json()["type"] == "session_started"

        with client.websocket_connect(f"/ws/analyze?ticket={t_bob}") as ws_b:
            ws_b.send_json({"type": "start", "mode": "deepfake_detection", "session_id": "owned-sess-1"})
            err = ws_b.receive_json()
            assert err["type"] == "error"
            assert err["error_code"] == "DUPLICATE_SESSION"
            assert str(alice.id) not in str(err)
            assert alice.email not in str(err)

    assert "owned-sess-1" not in ws_unified._active_sessions


def test_ws_v1_session_ownership_conflict_blocks_other_user(monkeypatch):
    alice = _mock_user("uid-v1-owner")
    bob = _mock_user("uid-v1-intruder")
    tickets: dict[str, dict] = {}
    t_alice = _make_ticket(tickets, "secret-v1-owner-1", alice.id)
    t_bob = _make_ticket(tickets, "secret-v1-intruder-2", bob.id)
    _install_fake_ws_db(monkeypatch, {alice.id: alice, bob.id: bob}, tickets)
    client = TestClient(app)

    with client.websocket_connect(f"/ws/v1/analyze?ticket={t_alice}") as ws_a:
        ws_a.send_json({"type": "start", "session_id": "owned-v1-sess"})
        assert ws_a.receive_json()["type"] == "ready"

        with client.websocket_connect(f"/ws/v1/analyze?ticket={t_bob}") as ws_b:
            ws_b.send_json({"type": "start", "session_id": "owned-v1-sess"})
            err = ws_b.receive_json()
            assert err["type"] == "error"
            assert err["error_code"] == "DUPLICATE_SESSION"
            assert str(alice.id) not in str(err)
            assert alice.email not in str(err)

    assert session_manager.active_count() == 0


def test_ws_internal_api_key_header_preserved_without_db(monkeypatch):
    _, db_opened = _install_fake_ws_db(monkeypatch, {}, {})
    mock_df = AsyncMock(return_value=DeepfakeDetectionResult(label="GENUINE", confidence=0.9, is_deepfake=False))
    client = TestClient(app)

    with patch("app.api.routes.ws_unified.deepfake_service.detect", mock_df):
        with client.websocket_connect(
            "/ws/analyze", headers={"X-API-Key": "ws-internal-secret-key"}
        ) as ws:
            ws.send_json({
                "type": "start",
                "mode": "deepfake_detection",
                "session_id": "sess-internal-api-key",
                "audio_format": "pcm_s16le",
                "sample_rate": 16000,
                "channels": 1,
            })
            assert ws.receive_json()["type"] == "session_started"
            ws.send_bytes(_pcm_bytes(0.5))
            ws.send_json({"type": "end"})
            while True:
                evt = ws.receive_json()
                if evt["type"] == "final_result":
                    final_evt = evt
                    break

    assert final_evt["status"] == "completed"
    assert "report_id" not in final_evt
    assert db_opened["count"] == 0
