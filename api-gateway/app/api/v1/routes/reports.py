"""User-scoped analysis reports endpoints with resource ownership enforcement."""

from __future__ import annotations

import uuid
from fastapi import APIRouter, Depends, HTTPException, Query, Request, status
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.firebase_auth import AuthenticatedUser, get_current_user
from app.core.rate_limiter import enforce_rate_limit, reports_rate_limiter
from app.db.database import (
    create_audit_log,
    delete_report_by_id,
    get_db_session,
    get_report_by_id,
    list_reports_for_user,
)


async def _enforce_reports_rate_limit(request: Request) -> None:
    enforce_rate_limit(reports_rate_limiter, request, scope="reports")


router = APIRouter(
    prefix="/reports",
    tags=["Reports"],
    dependencies=[Depends(_enforce_reports_rate_limit)],
)


def serialize_report(r) -> dict:
    return {
        "id": str(r.id),
        "user_id": str(r.user_id),
        "session_id": r.session_id,
        "analysis_result": r.analysis_result,
        "risk_level": r.risk_level,
        "created_at": r.created_at.isoformat(),
    }


def _parse_report_uuid(report_id: str) -> uuid.UUID:
    try:
        return uuid.UUID(report_id)
    except ValueError:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Invalid report ID format",
        )


def assert_report_access(report, current_user: AuthenticatedUser) -> bool:
    """Return True if caller is owner or admin; returns False otherwise."""
    return str(report.user_id) == current_user.id or current_user.role == "admin"


@router.get("")
async def list_my_reports(
    limit: int = Query(default=50, ge=1, le=200),
    offset: int = Query(default=0, ge=0, le=100000),
    current_user: AuthenticatedUser = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
):
    """List analysis reports owned by the authenticated user."""
    reports = await list_reports_for_user(
        session, uuid.UUID(current_user.id), limit=limit, offset=offset
    )
    return {"reports": [serialize_report(r) for r in reports]}


@router.get("/{report_id}")
async def get_report(
    report_id: str,
    request: Request,
    current_user: AuthenticatedUser = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
):
    """Retrieve a specific report, enforcing resource ownership (403 if not owner/admin)."""
    report_uuid = _parse_report_uuid(report_id)

    report = await get_report_by_id(session, report_uuid)
    if report is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Report not found",
        )
    if not assert_report_access(report, current_user):
        await create_audit_log(
            session,
            user_id=uuid.UUID(current_user.id),
            action="REPORT_ACCESS_DENIED",
            resource_type="report",
            resource_id=str(report.id),
            metadata={"reason": "not_owner_or_admin"},
            request_id=getattr(request.state, "request_id", ""),
        )
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="You do not have permission to access this report",
        )
    if str(report.user_id) != current_user.id and current_user.role == "admin":
        await create_audit_log(
            session,
            user_id=uuid.UUID(current_user.id),
            action="ADMIN_REPORT_VIEWED",
            resource_type="report",
            resource_id=str(report.id),
            metadata={"owner_user_id": str(report.user_id)},
            request_id=getattr(request.state, "request_id", ""),
        )
    return serialize_report(report)


@router.delete("/{report_id}")
async def delete_report(
    report_id: str,
    request: Request,
    current_user: AuthenticatedUser = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
):
    """Delete a specific report, enforcing resource ownership (403 if not owner/admin)."""
    report_uuid = _parse_report_uuid(report_id)

    report = await get_report_by_id(session, report_uuid)
    if report is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Report not found",
        )
    if not assert_report_access(report, current_user):
        await create_audit_log(
            session,
            user_id=uuid.UUID(current_user.id),
            action="REPORT_DELETE_DENIED",
            resource_type="report",
            resource_id=str(report.id),
            metadata={"reason": "not_owner_or_admin"},
            request_id=getattr(request.state, "request_id", ""),
        )
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="You do not have permission to delete this report",
        )

    owner_id = str(report.user_id)
    deleted = await delete_report_by_id(session, report_uuid)
    if not deleted:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Report not found",
        )

    await create_audit_log(
        session,
        user_id=uuid.UUID(current_user.id),
        action="REPORT_DELETED",
        resource_type="report",
        resource_id=str(report_uuid),
        metadata={
            "owner_user_id": owner_id,
            "deleted_by_admin": current_user.role == "admin" and owner_id != current_user.id,
        },
        request_id=getattr(request.state, "request_id", ""),
    )
    return {"status": "deleted", "id": str(report_uuid)}
