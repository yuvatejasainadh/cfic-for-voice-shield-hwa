"""Phase D R4 tests for HTTP security headers, CORS restrictions, and WebSocket hardening."""

from __future__ import annotations

import logging

import pytest
from fastapi.testclient import TestClient
from firebase_admin import auth as firebase_auth

from app.core.config import settings
from app.main import app


def test_security_headers_present_in_development(monkeypatch):
    monkeypatch.setattr(settings, "environment", "development")
    client = TestClient(app)
    resp = client.get("/health")
    assert resp.status_code == 200
    assert resp.headers["X-Content-Type-Options"] == "nosniff"
    assert resp.headers["X-Frame-Options"] == "DENY"
    assert resp.headers["Referrer-Policy"] == "no-referrer"
    assert resp.headers["Cache-Control"] == "no-store"
    assert "Strict-Transport-Security" not in resp.headers
    assert "X-Request-ID" in resp.headers


def test_hsts_header_enabled_in_non_development_environment(monkeypatch):
    monkeypatch.setattr(settings, "environment", "production")
    client = TestClient(app)
    resp = client.get("/health")
    assert resp.status_code == 200
    assert resp.headers["Strict-Transport-Security"] == "max-age=31536000; includeSubDomains"


def test_cors_allows_configured_origin_and_restricts_methods_headers():
    client = TestClient(app)
    preflight = client.options(
        "/api/v1/detect",
        headers={
            "Origin": "http://localhost:3000",
            "Access-Control-Request-Method": "POST",
            "Access-Control-Request-Headers": "Authorization, X-API-Key, Content-Type",
        },
    )
    assert preflight.status_code == 200
    assert preflight.headers.get("access-control-allow-origin") == "http://localhost:3000"
    allowed_methods = {
        m.strip().upper()
        for m in preflight.headers.get("access-control-allow-methods", "").split(",")
        if m.strip()
    }
    assert allowed_methods == {"GET", "POST", "PATCH", "DELETE", "OPTIONS"}
    allowed_headers = {
        h.strip().lower()
        for h in preflight.headers.get("access-control-allow-headers", "").split(",")
        if h.strip()
    }
    assert {"authorization", "content-type", "x-api-key", "x-request-id"}.issubset(allowed_headers)


def test_cors_rejects_disallowed_origin_and_method():
    client = TestClient(app)
    preflight = client.options(
        "/api/v1/detect",
        headers={
            "Origin": "https://evil.example.com",
            "Access-Control-Request-Method": "POST",
        },
    )
    assert "access-control-allow-origin" not in preflight.headers

    bad_method = client.options(
        "/api/v1/detect",
        headers={
            "Origin": "http://localhost:3000",
            "Access-Control-Request-Method": "TRACE",
        },
    )
    assert bad_method.status_code == 400


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
def test_ws_allows_configured_origin_with_valid_api_key(endpoint: str, monkeypatch):
    monkeypatch.setattr(settings, "api_key", "ws-hardening-key")
    client = TestClient(app)
    with client.websocket_connect(
        endpoint,
        headers={
            "Origin": "http://localhost:3000",
            "X-API-Key": "ws-hardening-key",
        },
    ) as ws:
        ws.close()


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
def test_ws_allows_omitted_origin_for_internal_clients(endpoint: str, monkeypatch):
    monkeypatch.setattr(settings, "api_key", "ws-hardening-key")
    client = TestClient(app)
    with client.websocket_connect(
        endpoint,
        headers={"X-API-Key": "ws-hardening-key"},
    ) as ws:
        ws.close()


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
def test_ws_rejects_disallowed_origin_even_with_valid_api_key(endpoint: str, monkeypatch):
    monkeypatch.setattr(settings, "api_key", "ws-hardening-key")
    client = TestClient(app)
    with pytest.raises(Exception):
        with client.websocket_connect(
            endpoint,
            headers={
                "Origin": "https://attacker.example.com",
                "X-API-Key": "ws-hardening-key",
            },
        ):
            pass


@pytest.mark.parametrize("endpoint", ["/ws/analyze", "/ws/v1/analyze"])
@pytest.mark.parametrize(
    "bad_auth",
    ["Bearer invalid-ws-token-secret", "Basic dXNlcjpwYXNz", ""],
)
def test_ws_rejects_invalid_authorization_header_even_with_valid_api_key(
    endpoint: str, bad_auth: str, monkeypatch, caplog
):
    monkeypatch.setattr(settings, "api_key", "ws-hardening-key")
    monkeypatch.setattr("app.core.firebase_auth.ensure_firebase_initialized", lambda: None)

    def fake_verify(id_token: str, check_revoked: bool = True):
        raise firebase_auth.InvalidIdTokenError("Invalid token")

    monkeypatch.setattr(firebase_auth, "verify_id_token", fake_verify)
    client = TestClient(app)

    with caplog.at_level(logging.WARNING):
        with pytest.raises(Exception):
            with client.websocket_connect(
                endpoint,
                headers={
                    "Authorization": bad_auth,
                    "X-API-Key": "ws-hardening-key",
                },
            ):
                pass

    if bad_auth:
        assert bad_auth not in caplog.text
    assert "ws-hardening-key" not in caplog.text
