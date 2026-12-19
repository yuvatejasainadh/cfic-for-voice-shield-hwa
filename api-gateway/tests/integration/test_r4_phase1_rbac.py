"""Phase 1 R4 RBAC tests for dual Firebase Bearer / X-API-Key auth on audio endpoints."""

from __future__ import annotations

import io
import struct
import uuid
import wave
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest
from firebase_admin import auth as firebase_auth
from httpx import ASGITransport, AsyncClient

from app.api.routes import rate_limiter
from app.core.concurrency import concurrency_manager
from app.core.config import settings
from app.core.firebase_auth import authenticate_user_or_api_key
from app.db.database import get_db_session
from app.main import app
from app.schemas.analysis import AnalysisResponse, FinalOutcome, RiskLevel

AUDIO_ENDPOINTS = (
    "/v1/analyze",
    "/api/v1/detect",
    "/api/v1/risk-assessment",
    "/api/v1/analyze",
)


def _make_wav_bytes(duration_s: float = 0.5, sample_rate: int = 16000) -> bytes:
    buf = io.BytesIO()
    num_frames = int(duration_s * sample_rate)
    with wave.open(buf, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sample_rate)
        wf.writeframes(struct.pack("<" + "h" * num_frames, *([0] * num_frames)))
    return buf.getvalue()


@pytest.fixture(autouse=True)
def _reset_state(monkeypatch):
    rate_limiter.reset()
    concurrency_manager.reset()
    monkeypatch.setattr(settings, "api_key", "internal-test-api-key")
    yield
    app.dependency_overrides.pop(get_db_session, None)


def _mock_firebase(monkeypatch, users: dict[str, dict]):
    monkeypatch.setattr("app.core.firebase_auth.ensure_firebase_initialized", lambda: None)

    def fake_verify(id_token: str, check_revoked: bool = True):
        if id_token == "expired-token":
            raise firebase_auth.ExpiredIdTokenError("Token expired", cause=None)
        if id_token == "revoked-token":
            raise firebase_auth.RevokedIdTokenError("Token revoked")
        if id_token == "disabled-fb-token":
            raise firebase_auth.UserDisabledError("User disabled")
        if id_token not in users:
            raise firebase_auth.InvalidIdTokenError("Invalid token")
        return users[id_token]

    monkeypatch.setattr(firebase_auth, "verify_id_token", fake_verify)


def _install_fake_db(monkeypatch, user_records: dict[str, SimpleNamespace]):
    """Install a fake DB session & CRUD mocks so Phase 1 tests run without external Postgres."""
    saved_reports: list[dict] = []
    db_opened = {"count": 0}

    async def fake_get_db():
        db_opened["count"] += 1
        yield object()

    async def fake_get_user_by_uid(session, firebase_uid: str):
        return user_records.get(firebase_uid)

    async def fake_provision(session, firebase_uid: str, email: str, full_name: str = ""):
        user = user_records.get(firebase_uid)
        if user is None:
            user = SimpleNamespace(
                id=uuid.uuid4(),
                firebase_uid=firebase_uid,
                email=email,
                full_name=full_name,
                role="user",
                account_status="active",
            )
            user_records[firebase_uid] = user
            return user, True
        return user, False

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
    monkeypatch.setattr("app.core.firebase_auth.get_user_by_uid", fake_get_user_by_uid)
    monkeypatch.setattr("app.core.firebase_auth.provision_user_idempotent", fake_provision)
    monkeypatch.setattr("app.core.firebase_auth.create_report", fake_create_report)
    return saved_reports, db_opened


def _mock_analysis_response(request_id: str = "req-1") -> AnalysisResponse:
    return AnalysisResponse(
        request_id=request_id,
        final_outcome=FinalOutcome.FAKE,
        reason_code="ACOUSTIC_SPOOF_DETECTED",
        pella_status="success",
        rias_transcription_status="success",
        rias_risk_status="success",
        rias_risk_level=RiskLevel.HIGH,
    )


@pytest.mark.parametrize("endpoint", AUDIO_ENDPOINTS)
async def test_unauthenticated_request_returns_401(endpoint: str):
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.post(
            endpoint,
            files={"file": ("sample.wav", _make_wav_bytes(), "audio/wav")},
        )
    assert resp.status_code == 401
    assert resp.json()["error_code"] == "UNAUTHORIZED"


@pytest.mark.parametrize("endpoint", AUDIO_ENDPOINTS)
async def test_invalid_bearer_never_falls_back_to_valid_api_key(endpoint: str, monkeypatch):
    _mock_firebase(monkeypatch, {})
    _install_fake_db(monkeypatch, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.post(
            endpoint,
            headers={
                "Authorization": "Bearer invalid-token",
                "X-API-Key": "internal-test-api-key",
            },
            files={"file": ("sample.wav", _make_wav_bytes(), "audio/wav")},
        )
    assert resp.status_code == 401


@pytest.mark.parametrize("endpoint", AUDIO_ENDPOINTS)
async def test_malformed_authorization_never_falls_back_to_valid_api_key(endpoint: str, monkeypatch):
    _mock_firebase(monkeypatch, {})
    _install_fake_db(monkeypatch, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.post(
            endpoint,
            headers={
                "Authorization": "Basic dXNlcjpwYXNz",
                "X-API-Key": "internal-test-api-key",
            },
            files={"file": ("sample.wav", _make_wav_bytes(), "audio/wav")},
        )
    assert resp.status_code == 401


@pytest.mark.parametrize("endpoint", AUDIO_ENDPOINTS)
async def test_empty_authorization_header_fails_closed(endpoint: str, monkeypatch):
    _mock_firebase(monkeypatch, {})
    _install_fake_db(monkeypatch, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.post(
            endpoint,
            headers={
                "Authorization": "",
                "X-API-Key": "internal-test-api-key",
            },
            files={"file": ("sample.wav", _make_wav_bytes(), "audio/wav")},
        )
    assert resp.status_code == 401


@pytest.mark.parametrize("endpoint", AUDIO_ENDPOINTS)
async def test_disabled_firebase_user_returns_403_even_with_api_key(endpoint: str, monkeypatch):
    _mock_firebase(
        monkeypatch,
        {"disabled-user-tok": {"uid": "uid-dis", "email": "dis@example.com", "name": "Disabled"}},
    )
    _install_fake_db(
        monkeypatch,
        {
            "uid-dis": SimpleNamespace(
                id=uuid.uuid4(),
                firebase_uid="uid-dis",
                email="dis@example.com",
                full_name="Disabled",
                role="user",
                account_status="disabled",
            )
        },
    )
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.post(
            endpoint,
            headers={
                "Authorization": "Bearer disabled-user-tok",
                "X-API-Key": "internal-test-api-key",
            },
            files={"file": ("sample.wav", _make_wav_bytes(), "audio/wav")},
        )
    assert resp.status_code == 403


async def test_api_key_only_does_not_open_db_session(monkeypatch):
    _, db_opened = _install_fake_db(monkeypatch, {})
    mock_pella = AsyncMock(return_value={"status": "success", "prediction": "GENUINE", "score": 0.91})
    with patch("app.services.deepfake_service.deepfake_service.pella_client.predict", mock_pella):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
            resp = await ac.post(
                "/api/v1/detect",
                headers={"X-API-Key": "internal-test-api-key"},
                files={"file": ("sample.wav", _make_wav_bytes(), "audio/wav")},
            )
    assert resp.status_code == 200
    assert db_opened["count"] == 0
    assert "X-Report-ID" not in resp.headers


async def test_firebase_user_persists_owned_report_on_all_audio_endpoints(monkeypatch):
    user_id = uuid.uuid4()
    _mock_firebase(
        monkeypatch,
        {"user-tok": {"uid": "uid-alice", "email": "alice@example.com", "name": "Alice"}},
    )
    saved_reports, _ = _install_fake_db(
        monkeypatch,
        {
            "uid-alice": SimpleNamespace(
                id=user_id,
                firebase_uid="uid-alice",
                email="alice@example.com",
                full_name="Alice",
                role="user",
                account_status="active",
            )
        },
    )

    mock_orch = AsyncMock(return_value=_mock_analysis_response())
    mock_pella = AsyncMock(return_value={"status": "success", "prediction": "FAKE", "score": 0.96})
    mock_cloud = AsyncMock(
        return_value={
            "status": "success",
            "lid": {"status": "success", "language": "en"},
            "spoof": {"status": "skipped", "prediction": None, "score": None},
            "transcription": {"status": "success", "text": "Share OTP", "language": "en"},
            "rias": {"status": "success", "risk_level": "HIGH"},
        }
    )
    headers = {"Authorization": "Bearer user-tok"}
    wav = _make_wav_bytes()

    with (
        patch("app.api.routes.analyze_audio", mock_orch),
        patch("app.api.v1.routes.analysis.analyze_audio", mock_orch),
        patch("app.services.deepfake_service.deepfake_service.pella_client.predict", mock_pella),
        patch(
            "app.services.risk_assessment_service.risk_assessment_service.cloud_client.run_inference",
            mock_cloud,
        ),
    ):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
            for endpoint in AUDIO_ENDPOINTS:
                resp = await ac.post(
                    endpoint,
                    headers=headers,
                    files={"file": ("sample.wav", wav, "audio/wav")},
                )
                assert resp.status_code == 200, f"{endpoint} failed: {resp.text}"
                assert "X-Report-ID" in resp.headers

    assert len(saved_reports) == 4
    assert all(r["user_id"] == user_id for r in saved_reports)
    assert {r["analysis_result"]["task"] for r in saved_reports} == {
        "analyze",
        "deepfake_detection",
        "risk_assessment",
        "combined_analysis",
    }


async def test_role_restriction_rejects_unauthorized_role_with_403(monkeypatch):
    _mock_firebase(
        monkeypatch,
        {"user-tok": {"uid": "uid-norm", "email": "norm@example.com", "name": "Normal"}},
    )
    _install_fake_db(
        monkeypatch,
        {
            "uid-norm": SimpleNamespace(
                id=uuid.uuid4(),
                firebase_uid="uid-norm",
                email="norm@example.com",
                full_name="Normal",
                role="user",
                account_status="active",
            )
        },
    )
    fake_request = SimpleNamespace(
        headers={"Authorization": "Bearer user-tok"},
        scope={"app": app},
    )
    with pytest.raises(Exception) as exc_info:
        await authenticate_user_or_api_key(fake_request, allowed_roles=("admin",))
    assert getattr(exc_info.value, "status_code", None) == 403


async def test_firebase_user_rate_limiting_is_keyed_by_uid(monkeypatch):
    monkeypatch.setattr(rate_limiter, "max_requests", 1)
    _mock_firebase(
        monkeypatch,
        {
            "alice-tok": {"uid": "uid-a", "email": "a@example.com", "name": "A"},
            "bob-tok": {"uid": "uid-b", "email": "b@example.com", "name": "B"},
        },
    )
    _install_fake_db(monkeypatch, {})
    mock_pella = AsyncMock(return_value={"status": "success", "prediction": "GENUINE", "score": 0.9})
    wav = _make_wav_bytes()

    with patch("app.services.deepfake_service.deepfake_service.pella_client.predict", mock_pella):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
            r_a1 = await ac.post(
                "/api/v1/detect",
                headers={"Authorization": "Bearer alice-tok"},
                files={"file": ("s.wav", wav, "audio/wav")},
            )
            r_a2 = await ac.post(
                "/api/v1/detect",
                headers={"Authorization": "Bearer alice-tok"},
                files={"file": ("s.wav", wav, "audio/wav")},
            )
            r_b1 = await ac.post(
                "/api/v1/detect",
                headers={"Authorization": "Bearer bob-tok"},
                files={"file": ("s.wav", wav, "audio/wav")},
            )

    assert r_a1.status_code == 200
    assert r_a2.status_code == 429
    assert r_b1.status_code == 200


@pytest.mark.parametrize("token", ["expired-token", "revoked-token"])
async def test_expired_and_revoked_tokens_fail_closed_with_401(token: str, monkeypatch):
    _mock_firebase(monkeypatch, {})
    _install_fake_db(monkeypatch, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.post(
            "/api/v1/detect",
            headers={
                "Authorization": f"Bearer {token}",
                "X-API-Key": "internal-test-api-key",
            },
            files={"file": ("s.wav", _make_wav_bytes(), "audio/wav")},
        )
    assert resp.status_code == 401


async def test_admin_user_can_analyze_audio_and_owns_report(monkeypatch):
    admin_id = uuid.uuid4()
    _mock_firebase(
        monkeypatch,
        {"admin-tok": {"uid": "uid-admin", "email": "admin@example.com", "name": "Admin"}},
    )
    saved_reports, _ = _install_fake_db(
        monkeypatch,
        {
            "uid-admin": SimpleNamespace(
                id=admin_id,
                firebase_uid="uid-admin",
                email="admin@example.com",
                full_name="Admin",
                role="admin",
                account_status="active",
            )
        },
    )
    mock_pella = AsyncMock(return_value={"status": "success", "prediction": "GENUINE", "score": 0.92})
    with patch("app.services.deepfake_service.deepfake_service.pella_client.predict", mock_pella):
        async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
            resp = await ac.post(
                "/api/v1/detect",
                headers={"Authorization": "Bearer admin-tok"},
                files={"file": ("s.wav", _make_wav_bytes(), "audio/wav")},
            )
    assert resp.status_code == 200
    assert "X-Report-ID" in resp.headers
    assert len(saved_reports) == 1
    assert saved_reports[0]["user_id"] == admin_id


@pytest.mark.parametrize("endpoint", AUDIO_ENDPOINTS)
async def test_oversized_audio_returns_413_before_inference(endpoint: str, monkeypatch):
    monkeypatch.setattr(settings, "max_audio_bytes", 16)
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.post(
            endpoint,
            headers={"X-API-Key": "internal-test-api-key"},
            files={"file": ("big.wav", b"x" * 17, "audio/wav")},
        )
    assert resp.status_code == 413
    assert resp.json()["error_code"] == "AUDIO_PAYLOAD_TOO_LARGE"
    assert resp.json()["extra"]["max_bytes"] == 16


def test_auth_service_rate_limit_key_uses_fingerprint_not_raw_key(monkeypatch):
    from app.services.auth_service import AuthService
    from app.core.rate_limiter import InMemoryRateLimiter

    limiter = InMemoryRateLimiter(max_requests=5, window_seconds=60)
    svc = AuthService(limiter=limiter)
    raw_key = "super-secret-raw-api-key-value"
    monkeypatch.setattr(settings, "api_key", raw_key)
    fake_req = SimpleNamespace(
        headers={"X-API-Key": raw_key},
        client=SimpleNamespace(host="127.0.0.1"),
    )
    svc.verify_auth_and_rate_limit(fake_req)
    assert len(limiter._requests) == 1
    stored_key = next(iter(limiter._requests.keys()))
    assert raw_key not in stored_key
