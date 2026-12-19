"""Administrator-only endpoints for user management, reports review, and audit logs."""

from __future__ import annotations

import uuid
from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, Path, Query, Request, status
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.v1.routes.reports import serialize_report
from app.core.firebase_auth import AuthenticatedUser, require_admin
from app.core.rate_limiter import admin_rate_limiter, enforce_rate_limit
from app.db.database import (
    create_audit_log,
    get_db_session,
    get_user_by_uid,
    list_all_reports,
    list_audit_logs,
    list_users,
    update_user_role,
    update_user_status,
)


async def _enforce_admin_rate_limit(request: Request) -> None:
    enforce_rate_limit(admin_rate_limiter, request, scope="admin")


router = APIRouter(
    prefix="/admin",
    tags=["Admin"],
    dependencies=[Depends(_enforce_admin_rate_limit)],
)

MAX_PAGE_SIZE = 200
MAX_PAGE_OFFSET = 100000


class UpdateRoleRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    role: Literal["user", "admin"] = Field(..., description="Target role: 'user' or 'admin'")


class UpdateAccountStatusRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    account_status: Literal["active", "disabled"] = Field(
        ..., description="Target account status: 'active' or 'disabled'"
    )


def _serialize_user(u) -> dict:
    return {
        "id": str(u.id),
        "firebase_uid": u.firebase_uid,
        "email": u.email,
        "full_name": u.full_name,
        "role": u.role,
        "account_status": u.account_status,
        "created_at": u.created_at.isoformat(),
        "updated_at": u.updated_at.isoformat(),
    }


def _serialize_audit_log(log) -> dict:
    return {
        "id": str(log.id),
        "user_id": str(log.user_id) if log.user_id else None,
        "action": log.action,
        "resource_type": log.resource_type,
        "resource_id": log.resource_id,
        "metadata": log.metadata_,
        "created_at": log.created_at.isoformat(),
        "request_id": log.request_id,
    }


@router.get("/users")
async def admin_list_users(
    limit: int = Query(default=100, ge=1, le=MAX_PAGE_SIZE),
    offset: int = Query(default=0, ge=0, le=MAX_PAGE_OFFSET),
    _admin: AuthenticatedUser = Depends(require_admin),
    session: AsyncSession = Depends(get_db_session),
):
    """List all registered user profiles (admin only)."""
    users = await list_users(session, limit=limit, offset=offset)
    return {"users": [_serialize_user(u) for u in users]}


@router.patch("/users/{firebase_uid}/role")
async def admin_update_user_role(
    payload: UpdateRoleRequest,
    request: Request,
    firebase_uid: str = Path(..., min_length=1, max_length=128),
    admin: AuthenticatedUser = Depends(require_admin),
    session: AsyncSession = Depends(get_db_session),
):
    """Update a user's role (admin only) and record an audit log."""
    existing = await get_user_by_uid(session, firebase_uid)
    if existing is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="User not found",
        )
    previous_role = existing.role
    updated = await update_user_role(session, firebase_uid, payload.role)
    if updated is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="User not found",
        )
    await create_audit_log(
        session,
        user_id=uuid.UUID(admin.id),
        action="ROLE_UPDATED",
        resource_type="user",
        resource_id=str(updated.id),
        metadata={
            "target_firebase_uid": firebase_uid,
            "previous_role": previous_role,
            "new_role": payload.role,
        },
        request_id=getattr(request.state, "request_id", ""),
    )
    return _serialize_user(updated)


@router.patch("/users/{firebase_uid}/status")
async def admin_update_user_status(
    payload: UpdateAccountStatusRequest,
    request: Request,
    firebase_uid: str = Path(..., min_length=1, max_length=128),
    admin: AuthenticatedUser = Depends(require_admin),
    session: AsyncSession = Depends(get_db_session),
):
    """Enable or disable a user account (admin only) and record an audit log."""
    if firebase_uid == admin.firebase_uid and payload.account_status == "disabled":
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Administrators cannot disable their own account",
        )
    existing = await get_user_by_uid(session, firebase_uid)
    if existing is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="User not found",
        )
    previous_status = existing.account_status
    updated = await update_user_status(session, firebase_uid, payload.account_status)
    if updated is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="User not found",
        )
    await create_audit_log(
        session,
        user_id=uuid.UUID(admin.id),
        action="ACCOUNT_STATUS_UPDATED",
        resource_type="user",
        resource_id=str(updated.id),
        metadata={
            "target_firebase_uid": firebase_uid,
            "previous_status": previous_status,
            "new_status": payload.account_status,
        },
        request_id=getattr(request.state, "request_id", ""),
    )
    return _serialize_user(updated)


@router.get("/reports")
async def admin_list_reports(
    request: Request,
    limit: int = Query(default=100, ge=1, le=MAX_PAGE_SIZE),
    offset: int = Query(default=0, ge=0, le=MAX_PAGE_OFFSET),
    user_id: str | None = Query(default=None, description="Optional owner user UUID filter"),
    admin: AuthenticatedUser = Depends(require_admin),
    session: AsyncSession = Depends(get_db_session),
):
    """List analysis reports across users (admin only) with audit logging."""
    owner_uuid: uuid.UUID | None = None
    if user_id is not None:
        try:
            owner_uuid = uuid.UUID(user_id)
        except ValueError:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Invalid user_id format",
            )
    reports = await list_all_reports(session, limit=limit, offset=offset, user_id=owner_uuid)
    await create_audit_log(
        session,
        user_id=uuid.UUID(admin.id),
        action="ADMIN_REPORTS_LISTED",
        resource_type="report",
        resource_id=str(owner_uuid) if owner_uuid else "*",
        metadata={"count": len(reports), "limit": limit, "offset": offset},
        request_id=getattr(request.state, "request_id", ""),
    )
    return {"reports": [serialize_report(r) for r in reports]}


@router.get("/audit-logs")
async def admin_list_audit_logs(
    limit: int = Query(default=100, ge=1, le=MAX_PAGE_SIZE),
    offset: int = Query(default=0, ge=0, le=MAX_PAGE_OFFSET),
    _admin: AuthenticatedUser = Depends(require_admin),
    session: AsyncSession = Depends(get_db_session),
):
    """List security and administrative audit logs (admin only)."""
    logs = await list_audit_logs(session, limit=limit, offset=offset)
    return {"audit_logs": [_serialize_audit_log(log) for log in logs]}
