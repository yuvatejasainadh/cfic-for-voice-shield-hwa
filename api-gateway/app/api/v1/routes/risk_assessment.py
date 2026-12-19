"""Risk assessment route (POST /api/v1/risk-assessment)."""

from fastapi import APIRouter, Depends, File, Request, Response, UploadFile
from app.api.routes.analyze import get_request_id, verify_api_key_and_rate_limit
from app.core.concurrency import concurrency_manager
from app.core.config import settings
from app.core.errors import AudioPayloadTooLargeException, CFICException, ErrorResponse
from app.core.firebase_auth import RequestPrincipal, persist_user_report
from app.schemas.v1_endpoints import RiskAssessmentResponse
from app.services.audio_decoder import AudioDecodeError, audio_decoder
from app.services.audio_service import audio_service
from app.services.risk_assessment_service import risk_assessment_service

router = APIRouter()


@router.post(
    "/risk-assessment",
    response_model=RiskAssessmentResponse,
    tags=["Risk Assessment"],
    summary="Assess conversational fraud and social engineering risk from audio",
    description=(
        "Accepts an audio file, performs Vakgyata language identification (en/te/hi), "
        "routes to the language-specific ASR service, and forwards the transcript to "
        "internal RIAS-Gemma. Strictly skips PellaV2 deepfake detection."
    ),
    responses={
        400: {"model": ErrorResponse, "description": "Missing, empty, or corrupted audio payload"},
        401: {"model": ErrorResponse, "description": "Missing or invalid authentication credentials"},
        403: {"model": ErrorResponse, "description": "Disabled user account or insufficient role"},
        413: {"model": ErrorResponse, "description": "Audio payload too large"},
        415: {"model": ErrorResponse, "description": "Unsupported audio format"},
        422: {"model": ErrorResponse, "description": "Unsupported or uncertain audio language"},
        429: {"model": ErrorResponse, "description": "Rate limit exceeded"},
        503: {"model": ErrorResponse, "description": "ASR or RIAS-Gemma service unavailable"},
        504: {"model": ErrorResponse, "description": "Risk assessment pipeline timeout"},
    },
)
async def assess_risk(
    request: Request,
    http_response: Response,
    file: UploadFile = File(..., description="Audio file payload (WAV/MP3/FLAC/OGG)"),
    principal: RequestPrincipal = Depends(verify_api_key_and_rate_limit),
) -> RiskAssessmentResponse:
    """Validate audio and run LID -> ASR -> RIAS-Gemma without PellaV2."""
    req_id = get_request_id(request)
    content = await file.read(settings.max_audio_bytes + 1)
    if len(content) > settings.max_audio_bytes:
        raise AudioPayloadTooLargeException(
            max_bytes=settings.max_audio_bytes,
            actual_bytes=len(content),
        )
    filename = file.filename or "audio.wav"
    content_type = file.content_type or "audio/wav"

    audio_service.validate_audio_payload(
        content=content,
        filename=filename,
        content_type=content_type,
    )

    try:
        canonical = audio_decoder.decode_to_canonical(content)
        canonical_wav = canonical.wav_bytes
    except AudioDecodeError as exc:
        raise CFICException(status_code=exc.status_code, error_code=exc.code, detail=exc.message)

    async with concurrency_manager.acquire_slot():
        result = await risk_assessment_service.assess_audio(
            audio=canonical_wav,
            filename="audio.wav",
            content_type="audio/wav",
            request_id=req_id,
        )

    if principal.is_firebase:
        result_payload = (
            result.model_dump(mode="json") if hasattr(result, "model_dump") else dict(result)
        )
        report_id = await persist_user_report(
            request,
            principal,
            session_id=req_id,
            analysis_result={"task": "risk_assessment", **result_payload},
            risk_level=str(result_payload.get("risk_level", "")),
        )
        if report_id:
            http_response.headers["X-Report-ID"] = report_id

    return RiskAssessmentResponse(
        success=True,
        task="risk_assessment",
        result=result,
    )
