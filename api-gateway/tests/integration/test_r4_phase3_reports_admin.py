"""Phase 3 R4 tests for report ownership, strict admin validation, pagination, and audit logs."""

from __future__ import annotations

import uuid
from datetime import datetime, timezone
from types import SimpleNamespace

import pytest
from firebase_admin import auth as firebase_auth
from httpx import ASGITransport, AsyncClient

from app.db.database import get_db_session
from app.main import app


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


def _make_report(owner: SimpleNamespace, session_id: str = "sess-1", risk_level: str = "LOW") -> SimpleNamespace:
    return SimpleNamespace(
        id=uuid.uuid4(),
        user_id=owner.id,
        session_id=session_id,
        analysis_result={"verdict": "GENUINE"},
        risk_level=risk_level,
        created_at=datetime.now(timezone.utc),
    )


def _install_fake_env(monkeypatch, users_by_uid: dict[str, SimpleNamespace], reports: dict[uuid.UUID, SimpleNamespace]):
    audit_logs: list[SimpleNamespace] = []
    token_map = {
        f"tok-{u.firebase_uid}": {"uid": u.firebase_uid, "email": u.email, "name": u.full_name}
        for u in users_by_uid.values()
    }

    monkeypatch.setattr("app.core.firebase_auth.ensure_firebase_initialized", lambda: None)

    def fake_verify(id_token: str, check_revoked: bool = True):
        if id_token not in token_map:
            raise firebase_auth.InvalidIdTokenError("Invalid token")
        return token_map[id_token]

    monkeypatch.setattr(firebase_auth, "verify_id_token", fake_verify)

    async def fake_get_db():
        yield object()

    async def fake_get_user_by_uid(session, firebase_uid: str):
        return users_by_uid.get(firebase_uid)

    async def fake_list_users(session, limit: int = 100, offset: int = 0):
        return list(users_by_uid.values())[offset : offset + limit]

    async def fake_update_role(session, firebase_uid: str, new_role: str):
        u = users_by_uid.get(firebase_uid)
        if u is None:
            return None
        u.role = new_role
        u.updated_at = datetime.now(timezone.utc)
        return u

    async def fake_update_status(session, firebase_uid: str, new_status: str):
        u = users_by_uid.get(firebase_uid)
        if u is None:
            return None
        u.account_status = new_status
        u.updated_at = datetime.now(timezone.utc)
        return u

    async def fake_get_report(session, report_id: uuid.UUID):
        return reports.get(report_id)

    async def fake_list_reports_for_user(session, user_id: uuid.UUID, limit: int = 50, offset: int = 0):
        items = [r for r in reports.values() if r.user_id == user_id]
        return items[offset : offset + limit]

    async def fake_list_all_reports(session, limit: int = 100, offset: int = 0, user_id: uuid.UUID | None = None):
        items = [r for r in reports.values() if user_id is None or r.user_id == user_id]
        return items[offset : offset + limit]

    async def fake_delete_report(session, report_id: uuid.UUID):
        return reports.pop(report_id, None) is not None

    async def fake_create_audit(session, user_id, action, resource_type="", resource_id="", metadata=None, request_id=""):
        log = SimpleNamespace(
            id=uuid.uuid4(),
            user_id=user_id,
            action=action,
            resource_type=resource_type,
            resource_id=resource_id,
            metadata_=metadata or {},
            created_at=datetime.now(timezone.utc),
            request_id=request_id,
        )
        audit_logs.append(log)
        return log

    async def fake_list_audit(session, limit: int = 100, offset: int = 0):
        return audit_logs[offset : offset + limit]

    app.dependency_overrides[get_db_session] = fake_get_db
    monkeypatch.setattr("app.core.firebase_auth.get_user_by_uid", fake_get_user_by_uid)
    for mod in ("app.api.v1.routes.admin", "app.api.v1.routes.reports"):
        monkeypatch.setattr(f"{mod}.create_audit_log", fake_create_audit)
    monkeypatch.setattr("app.api.v1.routes.admin.get_user_by_uid", fake_get_user_by_uid)
    monkeypatch.setattr("app.api.v1.routes.admin.list_users", fake_list_users)
    monkeypatch.setattr("app.api.v1.routes.admin.update_user_role", fake_update_role)
    monkeypatch.setattr("app.api.v1.routes.admin.update_user_status", fake_update_status)
    monkeypatch.setattr("app.api.v1.routes.admin.list_all_reports", fake_list_all_reports)
    monkeypatch.setattr("app.api.v1.routes.admin.list_audit_logs", fake_list_audit)
    monkeypatch.setattr("app.api.v1.routes.reports.get_report_by_id", fake_get_report)
    monkeypatch.setattr("app.api.v1.routes.reports.list_reports_for_user", fake_list_reports_for_user)
    monkeypatch.setattr("app.api.v1.routes.reports.delete_report_by_id", fake_delete_report)
    return audit_logs


@pytest.fixture(autouse=True)
def _cleanup_overrides():
    yield
    app.dependency_overrides.pop(get_db_session, None)


async def test_unauthenticated_reports_and_admin_endpoints_return_401(monkeypatch):
    alice = _make_user("alice")
    _install_fake_env(monkeypatch, {"alice": alice}, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        for method, path in [
            ("GET", "/api/v1/reports"),
            ("GET", f"/api/v1/reports/{uuid.uuid4()}"),
            ("DELETE", f"/api/v1/reports/{uuid.uuid4()}"),
            ("GET", "/api/v1/admin/users"),
            ("GET", "/api/v1/admin/reports"),
            ("GET", "/api/v1/admin/audit-logs"),
            ("PATCH", "/api/v1/admin/users/alice/role"),
            ("PATCH", "/api/v1/admin/users/alice/status"),
        ]:
            resp = await ac.request(method, path)
            assert resp.status_code == 401, f"{method} {path} returned {resp.status_code}"


async def test_normal_user_accesses_only_own_reports_and_denials_are_audited(monkeypatch):
    alice = _make_user("alice")
    bob = _make_user("bob")
    r_alice = _make_report(alice, "alice-s1")
    r_bob = _make_report(bob, "bob-s1")
    reports = {r_alice.id: r_alice, r_bob.id: r_bob}
    audit_logs = _install_fake_env(monkeypatch, {"alice": alice, "bob": bob}, reports)

    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        headers_a = {"Authorization": "Bearer tok-alice"}

        # List returns only Alice's report
        lst = await ac.get("/api/v1/reports", headers=headers_a)
        assert lst.status_code == 200
        assert [r["id"] for r in lst.json()["reports"]] == [str(r_alice.id)]

        # Own read OK
        own = await ac.get(f"/api/v1/reports/{r_alice.id}", headers=headers_a)
        assert own.status_code == 200

        # Cross-user read denied & audited
        other = await ac.get(f"/api/v1/reports/{r_bob.id}", headers=headers_a)
        assert other.status_code == 403

        # Cross-user delete denied & audited
        del_other = await ac.delete(f"/api/v1/reports/{r_bob.id}", headers=headers_a)
        assert del_other.status_code == 403
        assert r_bob.id in reports

        # Own delete OK & audited
        del_own = await ac.delete(f"/api/v1/reports/{r_alice.id}", headers=headers_a)
        assert del_own.status_code == 200
        assert r_alice.id not in reports

    actions = [log.action for log in audit_logs]
    assert "REPORT_ACCESS_DENIED" in actions
    assert "REPORT_DELETE_DENIED" in actions
    assert "REPORT_DELETED" in actions


async def test_normal_user_gets_403_on_all_admin_endpoints(monkeypatch):
    alice = _make_user("alice")
    bob = _make_user("bob")
    _install_fake_env(monkeypatch, {"alice": alice, "bob": bob}, {})
    headers_a = {"Authorization": "Bearer tok-alice"}

    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        assert (await ac.get("/api/v1/admin/users", headers=headers_a)).status_code == 403
        assert (await ac.get("/api/v1/admin/reports", headers=headers_a)).status_code == 403
        assert (await ac.get("/api/v1/admin/audit-logs", headers=headers_a)).status_code == 403
        assert (
            await ac.patch(
                "/api/v1/admin/users/bob/role",
                headers=headers_a,
                json={"role": "admin"},
            )
        ).status_code == 403
        assert (
            await ac.patch(
                "/api/v1/admin/users/bob/status",
                headers=headers_a,
                json={"account_status": "disabled"},
            )
        ).status_code == 403

    assert bob.role == "user"
    assert bob.account_status == "active"


async def test_admin_can_review_cross_user_reports_and_actions_are_audited(monkeypatch):
    admin = _make_user("admin", role="admin")
    alice = _make_user("alice")
    bob = _make_user("bob")
    r_alice = _make_report(alice, "alice-s1")
    r_bob = _make_report(bob, "bob-s1")
    reports = {r_alice.id: r_alice, r_bob.id: r_bob}
    audit_logs = _install_fake_env(monkeypatch, {"admin": admin, "alice": alice, "bob": bob}, reports)
    headers_adm = {"Authorization": "Bearer tok-admin"}

    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        all_r = await ac.get("/api/v1/admin/reports", headers=headers_adm)
        assert all_r.status_code == 200
        assert len(all_r.json()["reports"]) == 2

        filtered = await ac.get(f"/api/v1/admin/reports?user_id={alice.id}", headers=headers_adm)
        assert filtered.status_code == 200
        assert [r["id"] for r in filtered.json()["reports"]] == [str(r_alice.id)]

        bad_filter = await ac.get("/api/v1/admin/reports?user_id=not-a-uuid", headers=headers_adm)
        assert bad_filter.status_code == 400

        viewed = await ac.get(f"/api/v1/reports/{r_bob.id}", headers=headers_adm)
        assert viewed.status_code == 200

        deleted = await ac.delete(f"/api/v1/reports/{r_bob.id}", headers=headers_adm)
        assert deleted.status_code == 200

    actions = [log.action for log in audit_logs]
    assert "ADMIN_REPORTS_LISTED" in actions
    assert "ADMIN_REPORT_VIEWED" in actions
    del_log = next(log for log in audit_logs if log.action == "REPORT_DELETED")
    assert del_log.metadata_["deleted_by_admin"] is True


@pytest.mark.parametrize(
    "payload",
    [
        {"role": "superadmin"},
        {"role": "owner"},
        {"role": ""},
        {"role": "ADMIN"},
        {"role": "admin", "account_status": "disabled"},
    ],
)
async def test_admin_role_update_rejects_invalid_roles_and_extra_fields(payload, monkeypatch):
    admin = _make_user("admin", role="admin")
    alice = _make_user("alice")
    _install_fake_env(monkeypatch, {"admin": admin, "alice": alice}, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.patch(
            "/api/v1/admin/users/alice/role",
            headers={"Authorization": "Bearer tok-admin"},
            json=payload,
        )
    assert resp.status_code == 422
    assert alice.role == "user"


async def test_admin_role_and_status_updates_record_audit_metadata_and_block_self_disable(monkeypatch):
    admin = _make_user("admin", role="admin")
    alice = _make_user("alice")
    audit_logs = _install_fake_env(monkeypatch, {"admin": admin, "alice": alice}, {})
    headers_adm = {"Authorization": "Bearer tok-admin"}

    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        # Cannot disable self
        self_dis = await ac.patch(
            "/api/v1/admin/users/admin/status",
            headers=headers_adm,
            json={"account_status": "disabled"},
        )
        assert self_dis.status_code == 400

        # Invalid status rejected strictly
        bad_status = await ac.patch(
            "/api/v1/admin/users/alice/status",
            headers=headers_adm,
            json={"account_status": "banned"},
        )
        assert bad_status.status_code == 422

        # Role update audited with previous & new role
        promoted = await ac.patch(
            "/api/v1/admin/users/alice/role",
            headers=headers_adm,
            json={"role": "admin"},
        )
        assert promoted.status_code == 200
        assert promoted.json()["role"] == "admin"

        # Status update audited with previous & new status
        disabled = await ac.patch(
            "/api/v1/admin/users/alice/status",
            headers=headers_adm,
            json={"account_status": "disabled"},
        )
        assert disabled.status_code == 200
        assert disabled.json()["account_status"] == "disabled"

    role_log = next(log for log in audit_logs if log.action == "ROLE_UPDATED")
    assert role_log.metadata_ == {
        "target_firebase_uid": "alice",
        "previous_role": "user",
        "new_role": "admin",
    }
    status_log = next(log for log in audit_logs if log.action == "ACCOUNT_STATUS_UPDATED")
    assert status_log.metadata_ == {
        "target_firebase_uid": "alice",
        "previous_status": "active",
        "new_status": "disabled",
    }


@pytest.mark.parametrize(
    "path",
    [
        "/api/v1/reports",
        "/api/v1/admin/users",
        "/api/v1/admin/reports",
        "/api/v1/admin/audit-logs",
    ],
)
@pytest.mark.parametrize("query", ["limit=0", "limit=-1", "limit=201", "offset=-1"])
async def test_pagination_bounds_enforced(path: str, query: str, monkeypatch):
    admin = _make_user("admin", role="admin")
    _install_fake_env(monkeypatch, {"admin": admin}, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.get(f"{path}?{query}", headers={"Authorization": "Bearer tok-admin"})
    assert resp.status_code == 422


async def test_admin_serializers_do_not_expose_sensitive_fields(monkeypatch):
    admin = _make_user("admin", role="admin")
    alice = _make_user("alice")
    _install_fake_env(monkeypatch, {"admin": admin, "alice": alice}, {})
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as ac:
        resp = await ac.get("/api/v1/admin/users?limit=2&offset=0", headers={"Authorization": "Bearer tok-admin"})
    assert resp.status_code == 200
    body_text = resp.text.lower()
    for forbidden in ("password", "api_key", "secret", "id_token", "refresh_token", "ticket"):
        assert forbidden not in body_text
