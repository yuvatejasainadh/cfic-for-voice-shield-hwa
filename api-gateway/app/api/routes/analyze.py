"""Audio analysis ingestion and orchestration routes."""

import uuid
from fastapi import APIRouter, Depends, File, Header, Request, Response, UploadFile
from app.core.concurrency import concurrency_manager
from app.core.config import settings
from app.core.errors import AudioPayloadTooLargeException, RateLimitExceededException
from app.core.firebase_auth import (
    RequestPrincipal,
    authenticate_user_or_api_key,
    persist_user_report,
)
from app.core.rate_limiter import (
    create_rate_limiter,
    hash_rate_limit_identifier,
)
from app.orchestration.analysis_orchestrator import analyze_audio
from app.schemas.analysis import AnalysisResponse
from app.services.audio_service import audio_service

router = APIRouter()

# Preserved module-level rate limiter (Redis-backed when CFIC_REDIS_URL is set, else in-memory)
rate_limiter = create_rate_limiter(
    max_requests=settings.rate_limit_requests,
    window_seconds=settings.rate_limit_window_seconds,
    namespace="cfic_rl_analyze",
)


def get_request_id(request: Request) -> str:
    """Retrieve existing X-Request-ID header or generate a new UUID."""
    req_id = request.headers.get("X-Request-ID")
    if not req_id:
        req_id = str(uuid.uuid4())
    return req_id


async def verify_api_key_and_rate_limit(
    request: Request,
    x_api_key: str | None = Header(default=None, alias="X-API-Key"),
) -> RequestPrincipal:
    """Authenticate Firebase Bearer user (fail-closed) or internal X-API-Key caller and enforce rate limits."""
    # 1. Dual Authentication: Firebase Bearer token (user/admin) OR trusted internal X-API-Key
    del x_api_key  # Header retained for OpenAPI documentation; extracted directly from request
    principal = await authenticate_user_or_api_key(request)

    # 2. Rate Limiting Key: hashed Firebase UID or client IP + SHA-256 API key fingerprint
    if principal.is_firebase and principal.user is not None:
        rate_key = f"user:{hash_rate_limit_identifier(principal.user.firebase_uid)}"
    else:
        client_ip = request.client.host if request.client else "unknown"
        rate_key = f"{hash_rate_limit_identifier(client_ip)}:{principal.api_key_fingerprint or 'anonymous'}"

    allowed, remaining, retry_after = rate_limiter.check(rate_key)
    if not allowed:
        raise RateLimitExceededException(retry_after=retry_after)
    return principal


@router.post(
    "/analyze",
    response_model=AnalysisResponse,
    tags=["Analysis"],
    summary="Analyze audio sample for synthetic speech and conversational risk",
)
async def analyze(
    request: Request,
    http_response: Response,
    file: UploadFile = File(..., description="Audio file payload (WAV/MP3/FLAC/OGG)"),
    principal: RequestPrincipal = Depends(verify_api_key_and_rate_limit),
) -> AnalysisResponse:
    """Accept an audio recording from VoiceShield, dispatch downstream analysis, and return decision outcome."""
    req_id = get_request_id(request)

    content = await file.read(settings.max_audio_bytes + 1)
    if len(content) > settings.max_audio_bytes:
        raise AudioPayloadTooLargeException(
            max_bytes=settings.max_audio_bytes,
            actual_bytes=len(content),
        )
    filename = file.filename or "audio.wav"
    content_type = file.content_type or "audio/wav"

    # Audio Validation: MIME type, file extension, payload size, decodability, duration cap
    audio_service.validate_audio_payload(
        content=content,
        filename=filename,
        content_type=content_type,
    )

    import app.api.routes as routes_module
    analyze_fn = getattr(routes_module, "analyze_audio", analyze_audio)

    # Bounded Concurrency & Queue Management
    async with concurrency_manager.acquire_slot() as queue_wait_ms:
        response = await analyze_fn(
            audio=content,
            filename=filename,
            content_type=content_type,
            request_id=req_id,
        )

        if response.latency_ms is not None:
            response.latency_ms["queue_wait"] = queue_wait_ms

        if principal.is_firebase:
            result_payload = (
                response.model_dump(mode="json")
                if hasattr(response, "model_dump")
                else dict(response)
            )
            raw_risk = getattr(response, "rias_risk_level", None)
            risk_level = raw_risk.value if hasattr(raw_risk, "value") else str(raw_risk or "")
            report_id = await persist_user_report(
                request,
                principal,
                session_id=req_id,
                analysis_result={"task": "analyze", **result_payload},
                risk_level=risk_level,
            )
            if report_id:
                http_response.headers["X-Report-ID"] = report_id

        return response
