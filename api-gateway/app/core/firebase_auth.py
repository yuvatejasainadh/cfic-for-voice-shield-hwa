"""Firebase Authentication, ID token verification, and RBAC dependencies."""

from __future__ import annotations

from contextlib import asynccontextmanager
import json
import logging
import uuid
from typing import Any, AsyncIterator, Callable, Literal

import firebase_admin
from fastapi import Depends, HTTPException, Request, WebSocket, status
from firebase_admin import auth as firebase_auth
from firebase_admin import credentials
from pydantic import BaseModel
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import settings
from app.core.errors import UnauthorizedException
from app.core.security import (
    extract_api_key,
    extract_ws_api_key,
    get_api_key_fingerprint,
    validate_api_key,
)
from app.db.database import (
    consume_ws_ticket,
    create_audit_log,
    create_report,
    get_db_session,
    get_session_factory,
    get_user_by_id,
    get_user_by_uid,
    provision_user_idempotent,
)

logger = logging.getLogger(__name__)

DEFAULT_USER_ROLES = ("user", "admin")
_FORBIDDEN_WS_API_KEY_PARAMS = frozenset({"api_key", "x-api-key", "x_api_key", "apikey"})


class AuthenticatedUser(BaseModel):
    """Verified user context resolved from Firebase ID token + PostgreSQL user store."""

    id: str
    firebase_uid: str
    email: str
    full_name: str
    role: str
    status: str


class RequestPrincipal(BaseModel):
    """Authenticated caller principal (Firebase end-user/admin or internal X-API-Key service)."""

    auth_type: Literal["firebase", "api_key"]
    user: AuthenticatedUser | None = None
    api_key_fingerprint: str | None = None

    @property
    def is_firebase(self) -> bool:
        return self.auth_type == "firebase" and self.user is not None

    @property
    def is_admin(self) -> bool:
        return self.is_firebase and self.user is not None and self.user.role == "admin"

    @property
    def user_id(self) -> str | None:
        return self.user.id if self.user is not None else None


def ensure_firebase_initialized() -> firebase_admin.App:
    """Initialize Firebase Admin SDK idempotently using environment configuration."""
    try:
        return firebase_admin.get_app()
    except ValueError:
        pass

    options: dict[str, Any] = {}
    if settings.firebase_project_id:
        options["projectId"] = settings.firebase_project_id

    cred = None
    if settings.firebase_credentials_json:
        cred_info = json.loads(settings.firebase_credentials_json)
        cred = credentials.Certificate(cred_info)
    elif settings.firebase_credentials_path:
        cred = credentials.Certificate(settings.firebase_credentials_path)
    else:
        cred = credentials.ApplicationDefault()

    return firebase_admin.initialize_app(cred, options=options or None)


def _extract_bearer_token(request: Request) -> str:
    """Extract Bearer token from Authorization header, raising 401 if missing or malformed."""
    auth_header = request.headers.get("Authorization")
    if not auth_header:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Missing Authorization header",
            headers={"WWW-Authenticate": "Bearer"},
        )
    parts = auth_header.split(" ", 1)
    if len(parts) != 2 or parts[0].lower() != "bearer" or not parts[1].strip():
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid Authorization header format. Expected 'Bearer <token>'",
            headers={"WWW-Authenticate": "Bearer"},
        )
    return parts[1].strip()


def verify_firebase_token(id_token: str) -> dict[str, Any]:
    """Verify a Firebase ID token using Firebase Admin SDK."""
    ensure_firebase_initialized()
    try:
        decoded = firebase_auth.verify_id_token(
            id_token,
            check_revoked=settings.firebase_check_revoked,
        )
        return decoded
    except firebase_auth.ExpiredIdTokenError:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Authentication token has expired",
            headers={"WWW-Authenticate": "Bearer"},
        )
    except firebase_auth.RevokedIdTokenError:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Authentication token has been revoked",
            headers={"WWW-Authenticate": "Bearer"},
        )
    except firebase_auth.UserDisabledError:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="User account is disabled",
        )
    except Exception as exc:
        logger.warning("Firebase ID token verification failed: %s", type(exc).__name__)
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid authentication credentials",
            headers={"WWW-Authenticate": "Bearer"},
        )


@asynccontextmanager
async def _open_db_session(connection: Request | WebSocket | None = None) -> AsyncIterator[AsyncSession]:
    """Yield a DB session lazily, honoring app.dependency_overrides[get_db_session] when present."""
    override = None
    if connection is not None:
        app = connection.scope.get("app")
        if app is not None:
            override = getattr(app, "dependency_overrides", {}).get(get_db_session)

    if override is not None:
        gen = override()
        session = await gen.__anext__()
        try:
            yield session
        finally:
            try:
                await gen.__anext__()
            except StopAsyncIteration:
                pass
        return

    factory = get_session_factory()
    async with factory() as session:
        try:
            yield session
            await session.commit()
        except Exception:
            await session.rollback()
            raise


async def _resolve_user_from_token(token: str, session: AsyncSession) -> AuthenticatedUser:
    """Verify a Firebase ID token and resolve/provision the active PostgreSQL user."""
    decoded = verify_firebase_token(token)

    uid = decoded.get("uid") or decoded.get("sub")
    if not uid:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Token missing subject identifier",
            headers={"WWW-Authenticate": "Bearer"},
        )

    email = decoded.get("email") or f"{uid}@firebase.local"
    full_name = decoded.get("name") or ""

    user = await get_user_by_uid(session, uid)
    if user is None:
        user, _ = await provision_user_idempotent(
            session,
            firebase_uid=uid,
            email=email,
            full_name=full_name,
        )

    if user.account_status != "active":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="User account is disabled",
        )

    return AuthenticatedUser(
        id=str(user.id),
        firebase_uid=user.firebase_uid,
        email=user.email,
        full_name=user.full_name,
        role=user.role,
        status=user.account_status,
    )


def _get_request_id(connection: Request | WebSocket | None) -> str:
    if connection is None:
        return ""
    return str(getattr(getattr(connection, "state", None), "request_id", "") or "")


def _get_request_path(connection: Request | WebSocket | None) -> str:
    if connection is None:
        return ""
    url = getattr(connection, "url", None)
    return str(getattr(url, "path", "") or "")


def _safe_reason_from_http_exception(exc: HTTPException) -> str:
    detail = str(exc.detail or "").lower()
    if "expired" in detail:
        return "token_expired"
    if "revoked" in detail:
        return "token_revoked"
    if "disabled" in detail:
        return "user_disabled"
    if "missing authorization" in detail:
        return "missing_authorization_header"
    if "format" in detail:
        return "malformed_authorization_header"
    if "subject" in detail:
        return "missing_subject"
    return "invalid_credentials"


async def _record_audit_best_effort(
    connection: Request | WebSocket | None,
    *,
    user_id: uuid.UUID | None,
    action: str,
    resource_type: str = "",
    resource_id: str = "",
    metadata: dict[str, Any] | None = None,
    session: AsyncSession | None = None,
) -> None:
    """Persist an audit log entry without exposing secrets or breaking auth responses."""
    req_id = _get_request_id(connection)
    try:
        if session is not None:
            await create_audit_log(
                session,
                user_id=user_id,
                action=action,
                resource_type=resource_type,
                resource_id=resource_id,
                metadata=metadata,
                request_id=req_id,
            )
            return
        async with _open_db_session(connection) as new_session:
            await create_audit_log(
                new_session,
                user_id=user_id,
                action=action,
                resource_type=resource_type,
                resource_id=resource_id,
                metadata=metadata,
                request_id=req_id,
            )
    except Exception as exc:
        logger.warning("audit_log_write_failed action=%s error=%s", action, type(exc).__name__)


async def get_current_user(
    request: Request,
    session: AsyncSession = Depends(get_db_session),
) -> AuthenticatedUser:
    """FastAPI dependency that verifies Firebase Bearer token and resolves user + role from PostgreSQL."""
    try:
        token = _extract_bearer_token(request)
        return await _resolve_user_from_token(token, session)
    except HTTPException as exc:
        if exc.status_code == status.HTTP_401_UNAUTHORIZED:
            await _record_audit_best_effort(
                request,
                user_id=None,
                action="AUTH_FAILED",
                resource_type="auth",
                resource_id=_get_request_path(request),
                metadata={
                    "auth_type": "firebase",
                    "reason": _safe_reason_from_http_exception(exc),
                },
                session=session,
            )
        raise


def require_roles(*allowed_roles: str) -> Callable[..., Any]:
    """FastAPI dependency factory requiring the Firebase user to have one of allowed_roles."""
    allowed = frozenset(allowed_roles)

    async def _role_checker(
        request: Request,
        current_user: AuthenticatedUser = Depends(get_current_user),
        session: AsyncSession = Depends(get_db_session),
    ) -> AuthenticatedUser:
        if current_user.role not in allowed:
            await _record_audit_best_effort(
                request,
                user_id=uuid.UUID(current_user.id),
                action="ROLE_ACCESS_DENIED",
                resource_type="rbac",
                resource_id=_get_request_path(request),
                metadata={
                    "auth_type": "firebase",
                    "reason": "insufficient_role",
                    "role": current_user.role,
                },
                session=session,
            )
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Insufficient permissions for this resource",
            )
        return current_user

    return _role_checker


async def require_admin(
    request: Request,
    current_user: AuthenticatedUser = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
) -> AuthenticatedUser:
    """FastAPI dependency requiring the 'admin' role."""
    if current_user.role != "admin":
        await _record_audit_best_effort(
            request,
            user_id=uuid.UUID(current_user.id),
            action="ADMIN_ACCESS_DENIED",
            resource_type="admin",
            resource_id=_get_request_path(request),
            metadata={
                "auth_type": "firebase",
                "reason": "insufficient_role",
                "role": current_user.role,
            },
            session=session,
        )
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Administrator privileges required",
        )
    return current_user


async def authenticate_user_or_api_key(
    request: Request,
    allowed_roles: tuple[str, ...] = DEFAULT_USER_ROLES,
) -> RequestPrincipal:
    """Authenticate either a Firebase Bearer user or a trusted internal X-API-Key caller.

    Fail-closed rule: if an Authorization header is present at all, it MUST be a valid
    Firebase Bearer token for an active user with an allowed role. It never falls back
    to X-API-Key when Authorization is present and invalid or unauthorized.
    """
    if request.headers.get("Authorization") is not None:
        try:
            token = _extract_bearer_token(request)
            async with _open_db_session(request) as session:
                user = await _resolve_user_from_token(token, session)
        except HTTPException as exc:
            if exc.status_code == status.HTTP_401_UNAUTHORIZED:
                await _record_audit_best_effort(
                    request,
                    user_id=None,
                    action="AUTH_FAILED",
                    resource_type="auth",
                    resource_id=request.url.path,
                    metadata={
                        "auth_type": "firebase",
                        "reason": _safe_reason_from_http_exception(exc),
                    },
                )
            raise
        if user.role not in allowed_roles:
            await _record_audit_best_effort(
                request,
                user_id=uuid.UUID(user.id),
                action="ROLE_ACCESS_DENIED",
                resource_type="rbac",
                resource_id=_get_request_path(request),
                metadata={
                    "auth_type": "firebase",
                    "reason": "insufficient_role",
                    "role": user.role,
                },
            )
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Insufficient permissions for this resource",
            )
        return RequestPrincipal(auth_type="firebase", user=user)

    api_key = extract_api_key(request)
    if not validate_api_key(api_key):
        raise UnauthorizedException(
            "Missing or invalid authentication credentials. Provide Authorization Bearer token or X-API-Key header"
        )
    return RequestPrincipal(
        auth_type="api_key",
        api_key_fingerprint=get_api_key_fingerprint(api_key),
    )


def require_user_or_api_key(
    allowed_roles: tuple[str, ...] = DEFAULT_USER_ROLES,
) -> Callable[..., Any]:
    """FastAPI dependency factory enforcing dual Firebase RBAC or internal X-API-Key auth."""

    async def _dependency(request: Request) -> RequestPrincipal:
        return await authenticate_user_or_api_key(request, allowed_roles=allowed_roles)

    return _dependency


def has_ws_api_key_query_param(websocket: WebSocket) -> bool:
    """Return True if a client attempts to pass a raw API key via WebSocket query parameters."""
    return any(key.strip().lower() in _FORBIDDEN_WS_API_KEY_PARAMS for key in websocket.query_params.keys())


def extract_ws_ticket(websocket: WebSocket) -> str | None:
    """Extract a single-use WebSocket ticket from query parameters without logging its value."""
    raw = websocket.query_params.get("ticket")
    if not raw or not raw.strip():
        return None
    return raw.strip()


async def authenticate_ws_connection(
    websocket: WebSocket,
    allowed_roles: tuple[str, ...] = DEFAULT_USER_ROLES,
) -> RequestPrincipal | None:
    """Authenticate a WebSocket upgrade using a single-use ticket or internal X-API-Key header.

    Security invariants:
    - Raw API keys in query parameters are always rejected.
    - If a `ticket` query parameter is present, auth is strictly validated against
      PostgreSQL (single-use atomic consumption + expiration + active user + role check)
      and never falls back to X-API-Key.
    - Raw ticket values and API keys are never written to logs.
    """
    if has_ws_api_key_query_param(websocket):
        logger.warning("ws_auth_rejected reason=api_key_in_query_param ticket=[REDACTED]")
        return None

    origin = websocket.headers.get("origin")
    if origin is not None:
        allowed_origins = {o.strip().rstrip("/").lower() for o in settings.ws_allowed_origins if o.strip()}
        normalized_origin = origin.strip().rstrip("/").lower()
        if not normalized_origin or normalized_origin not in allowed_origins:
            logger.warning("ws_auth_rejected reason=disallowed_origin")
            return None

    if "authorization" in websocket.headers:
        auth_header = websocket.headers.get("authorization") or ""
        parts = auth_header.split(" ", 1)
        if len(parts) != 2 or parts[0].lower() != "bearer" or not parts[1].strip():
            logger.warning("ws_auth_rejected reason=malformed_authorization_header")
            return None
        try:
            async with _open_db_session(websocket) as session:
                user = await _resolve_user_from_token(parts[1].strip(), session)
        except HTTPException:
            logger.warning("ws_auth_rejected reason=invalid_authorization_header")
            return None
        except Exception as exc:
            logger.warning(
                "ws_auth_rejected reason=authorization_verification_error error=%s",
                type(exc).__name__,
            )
            return None
        if user.role not in allowed_roles:
            logger.warning("ws_auth_rejected reason=insufficient_role user_id=%s role=%s", user.id, user.role)
            return None
        return RequestPrincipal(auth_type="firebase", user=user)

    if "ticket" in websocket.query_params:
        raw_ticket = extract_ws_ticket(websocket)
        ws_path = getattr(getattr(websocket, "url", None), "path", "") or ""
        if not raw_ticket:
            logger.warning("ws_auth_rejected reason=empty_ticket ticket=[REDACTED]")
            await _record_audit_best_effort(
                websocket,
                user_id=None,
                action="WS_TICKET_CONSUMPTION_FAILED",
                resource_type="ws_ticket",
                resource_id=ws_path,
                metadata={"auth_type": "ws_ticket", "reason": "empty_ticket"},
            )
            return None

        try:
            async with _open_db_session(websocket) as session:
                user_id = await consume_ws_ticket(session, raw_ticket)
                if user_id is None:
                    logger.warning("ws_auth_rejected reason=invalid_expired_or_reused_ticket ticket=[REDACTED]")
                    await _record_audit_best_effort(
                        websocket,
                        user_id=None,
                        action="WS_TICKET_CONSUMPTION_FAILED",
                        resource_type="ws_ticket",
                        resource_id=ws_path,
                        metadata={
                            "auth_type": "ws_ticket",
                            "reason": "invalid_expired_or_reused_ticket",
                        },
                        session=session,
                    )
                    return None
                user = await get_user_by_id(session, user_id)
                if user is None:
                    logger.warning("ws_auth_rejected reason=ticket_owner_not_found ticket=[REDACTED]")
                    await _record_audit_best_effort(
                        websocket,
                        user_id=None,
                        action="WS_TICKET_CONSUMPTION_FAILED",
                        resource_type="ws_ticket",
                        resource_id=ws_path,
                        metadata={"auth_type": "ws_ticket", "reason": "ticket_owner_not_found"},
                        session=session,
                    )
                    return None
                if user.account_status != "active":
                    logger.warning("ws_auth_rejected reason=user_disabled user_id=%s ticket=[REDACTED]", user.id)
                    await _record_audit_best_effort(
                        websocket,
                        user_id=user.id,
                        action="WS_TICKET_CONSUMPTION_FAILED",
                        resource_type="ws_ticket",
                        resource_id=ws_path,
                        metadata={"auth_type": "ws_ticket", "reason": "user_disabled"},
                        session=session,
                    )
                    return None
                if user.role not in allowed_roles:
                    logger.warning("ws_auth_rejected reason=insufficient_role user_id=%s role=%s ticket=[REDACTED]", user.id, user.role)
                    await _record_audit_best_effort(
                        websocket,
                        user_id=user.id,
                        action="WS_TICKET_CONSUMPTION_FAILED",
                        resource_type="ws_ticket",
                        resource_id=ws_path,
                        metadata={"auth_type": "ws_ticket", "reason": "insufficient_role"},
                        session=session,
                    )
                    return None
                await _record_audit_best_effort(
                    websocket,
                    user_id=user.id,
                    action="WS_TICKET_CONSUMED",
                    resource_type="ws_ticket",
                    resource_id=ws_path,
                    metadata={"auth_type": "ws_ticket", "reason": "consumed"},
                    session=session,
                )
        except Exception as exc:
            logger.warning("ws_auth_rejected reason=ticket_verification_error error=%s ticket=[REDACTED]", type(exc).__name__)
            return None

        return RequestPrincipal(
            auth_type="firebase",
            user=AuthenticatedUser(
                id=str(user.id),
                firebase_uid=user.firebase_uid,
                email=user.email,
                full_name=user.full_name,
                role=user.role,
                status=user.account_status,
            ),
        )

    api_key = extract_ws_api_key(websocket)
    if not validate_api_key(api_key):
        logger.warning("ws_auth_rejected reason=missing_or_invalid_credentials")
        return None

    return RequestPrincipal(
        auth_type="api_key",
        api_key_fingerprint=get_api_key_fingerprint(api_key),
    )


async def persist_user_report(
    request: Request | WebSocket,
    principal: RequestPrincipal,
    *,
    session_id: str,
    analysis_result: dict[str, Any],
    risk_level: str = "",
) -> str | None:
    """Persist an analysis report owned by the authenticated Firebase user and audit the submission.

    No-op for internal X-API-Key service callers (returns None without opening a DB session).
    """
    if not principal.is_firebase or principal.user is None:
        return None
    async with _open_db_session(request) as session:
        user_uuid = uuid.UUID(principal.user.id)
        report = await create_report(
            session,
            user_id=user_uuid,
            session_id=session_id,
            analysis_result=analysis_result,
            risk_level=risk_level,
        )
        await _record_audit_best_effort(
            request,
            user_id=user_uuid,
            action="AUDIO_ANALYSIS_SUBMITTED",
            resource_type="report",
            resource_id=str(report.id),
            metadata={
                "auth_type": principal.auth_type,
                "session_id": session_id,
                "task": str(analysis_result.get("task", "")),
                "risk_level": risk_level,
                "reason": "submitted",
            },
            session=session,
        )
        return str(report.id)
