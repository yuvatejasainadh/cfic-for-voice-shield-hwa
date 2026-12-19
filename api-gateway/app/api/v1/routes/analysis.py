"""Combined deepfake detection and risk assessment route (POST /api/v1/analyze)."""

from fastapi import APIRouter, Depends, File, Request, Response, UploadFile
from app.api.routes.analyze import get_request_id, verify_api_key_and_rate_limit
from app.core.concurrency import concurrency_manager
from app.core.config import settings
from app.core.errors import AudioPayloadTooLargeException, CFICException, ErrorResponse
from app.core.firebase_auth import RequestPrincipal, persist_user_report
from app.orchestration.analysis_orchestrator import analyze_audio
from app.schemas.analysis import AnalysisResponse, FinalOutcome, RiskLevel
from app.schemas.v1_endpoints import (
    CombinedAnalysisResponse,
    CombinedAnalysisResult,
    CombinedRiskSummary,
    DeepfakeDetectionResult,
)
from app.services.audio_decoder import AudioDecodeError, audio_decoder
from app.services.audio_service import audio_service

router = APIRouter()

_RISK_LEVEL_SCORES: dict[RiskLevel, int] = {
    RiskLevel.LOW: 15,
    RiskLevel.MEDIUM: 55,
    RiskLevel.HIGH: 87,
}


def _map_analysis_to_combined(resp: AnalysisResponse) -> CombinedAnalysisResponse:
    """Map orchestrator AnalysisResponse to standardized CombinedAnalysisResponse."""
    if resp.pella_status == "timeout" or resp.rias_risk_status == "timeout":
        raise CFICException(
            status_code=504,
            error_code="INFERENCE_TIMEOUT",
            detail="Downstream inference or risk assessment timed out",
        )

    if resp.pella_status != "success":
        raise CFICException(
            status_code=503,
            error_code="MODEL_SERVICE_UNAVAILABLE",
            detail=f"PellaV2 detection failed with status '{resp.pella_status}'",
        )

    if resp.rias_risk_status != "success" or resp.rias_risk_level is None:
        raise CFICException(
            status_code=503,
            error_code="RISK_ENGINE_UNAVAILABLE",
            detail=f"Risk Assessment Engine failed with status '{resp.rias_risk_status}'",
        )

    is_fake = resp.final_outcome == FinalOutcome.FAKE
    label = "FAKE" if is_fake else ("GENUINE" if resp.final_outcome == FinalOutcome.GENUINE else "INCONCLUSIVE")
    confidence = 0.95 if is_fake else (0.90 if label == "GENUINE" else 0.5)

    risk_level = resp.rias_risk_level
    risk_score = _RISK_LEVEL_SCORES[risk_level]

    if is_fake or risk_level == RiskLevel.HIGH:
        overall_status = "HIGH_RISK"
    elif risk_level == RiskLevel.MEDIUM:
        overall_status = "MEDIUM_RISK"
    else:
        overall_status = "LOW_RISK"

    return CombinedAnalysisResponse(
        success=True,
        task="combined_analysis",
        result=CombinedAnalysisResult(
            deepfake_detection=DeepfakeDetectionResult(
                label=label,
                confidence=confidence,
                is_deepfake=is_fake,
            ),
            risk_assessment=CombinedRiskSummary(
                risk_score=risk_score,
                risk_level=risk_level.value,
            ),
            overall_status=overall_status,
        ),
    )


@router.post(
    "/analyze",
    response_model=CombinedAnalysisResponse,
    tags=["Combined Analysis"],
    summary="Run combined deepfake detection and conversational risk assessment",
    description=(
        "Executes both PellaV2 deepfake detection and Risk Assessment Engine (RIAS) "
        "via the existing analysis orchestrator and returns a standardized combined response."
    ),
    responses={
        400: {"model": ErrorResponse, "description": "Missing, empty, or corrupted audio payload"},
        401: {"model": ErrorResponse, "description": "Missing or invalid authentication credentials"},
        403: {"model": ErrorResponse, "description": "Disabled user account or insufficient role"},
        413: {"model": ErrorResponse, "description": "Audio payload too large"},
        415: {"model": ErrorResponse, "description": "Unsupported audio format"},
        429: {"model": ErrorResponse, "description": "Rate limit exceeded"},
        503: {"model": ErrorResponse, "description": "Downstream model or risk service unavailable"},
        504: {"model": ErrorResponse, "description": "Downstream inference timeout"},
    },
)
async def analyze_combined(
    request: Request,
    http_response: Response,
    file: UploadFile = File(..., description="Audio file payload (WAV/MP3/FLAC/OGG)"),
    principal: RequestPrincipal = Depends(verify_api_key_and_rate_limit),
) -> CombinedAnalysisResponse:
    """Validate audio, run combined orchestrator, and return standardized combined result."""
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
        orchestrator_response = await analyze_audio(
            audio=canonical_wav,
            filename="audio.wav",
            content_type=content_type,
            request_id=req_id,
        )

    combined_response = _map_analysis_to_combined(orchestrator_response)

    if principal.is_firebase:
        report_id = await persist_user_report(
            request,
            principal,
            session_id=req_id,
            analysis_result=combined_response.model_dump(mode="json"),
            risk_level=combined_response.result.risk_assessment.risk_level,
        )
        if report_id:
            http_response.headers["X-Report-ID"] = report_id

    return combined_response
