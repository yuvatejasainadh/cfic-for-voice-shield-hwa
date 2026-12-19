"""Deepfake detection route (POST /api/v1/detect)."""

from fastapi import APIRouter, Depends, File, Request, Response, UploadFile
from app.api.routes.analyze import get_request_id, verify_api_key_and_rate_limit
from app.core.concurrency import concurrency_manager
from app.core.config import settings
from app.core.errors import AudioPayloadTooLargeException, CFICException, ErrorResponse
from app.core.firebase_auth import RequestPrincipal, persist_user_report
from app.schemas.v1_endpoints import DeepfakeDetectionResponse
from app.services.audio_decoder import AudioDecodeError, audio_decoder
from app.services.audio_segmenter import extract_pcm_from_wav, segment_canonical_audio
from app.services.audio_service import audio_service
from app.services.audio_window_buffer import AudioBufferError
from app.services.segment_inference import run_segmented_deepfake_inference

router = APIRouter()


@router.post(
    "/detect",
    response_model=DeepfakeDetectionResponse,
    tags=["Deepfake Detection"],
    summary="Detect synthetic or deepfake audio using PellaV2",
    description=(
        "Performs audio deepfake detection only using the PellaV2 inference service. "
        "Does not execute conversational risk assessment or the combined orchestrator."
    ),
    responses={
        400: {"model": ErrorResponse, "description": "Missing, empty, or corrupted audio payload"},
        401: {"model": ErrorResponse, "description": "Missing or invalid authentication credentials"},
        403: {"model": ErrorResponse, "description": "Disabled user account or insufficient role"},
        413: {"model": ErrorResponse, "description": "Audio payload too large"},
        415: {"model": ErrorResponse, "description": "Unsupported audio format"},
        429: {"model": ErrorResponse, "description": "Rate limit exceeded"},
        503: {"model": ErrorResponse, "description": "PellaV2 model service unavailable"},
        504: {"model": ErrorResponse, "description": "PellaV2 inference timeout"},
    },
)
async def detect_deepfake(
    request: Request,
    http_response: Response,
    file: UploadFile = File(..., description="Audio file payload (WAV/MP3/FLAC/OGG)"),
    principal: RequestPrincipal = Depends(verify_api_key_and_rate_limit),
) -> DeepfakeDetectionResponse:
    """Validate audio and run PellaV2 deepfake detection only."""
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
        pcm_bytes = extract_pcm_from_wav(canonical.wav_bytes)
        windows = segment_canonical_audio(
            pcm_bytes=pcm_bytes,
            sample_rate=16000,
            channels=1,
            window_duration_seconds=settings.ws_default_window_duration_seconds,
        )
    except AudioDecodeError as exc:
        raise CFICException(status_code=exc.status_code, error_code=exc.code, detail=exc.message)
    except AudioBufferError as exc:
        raise CFICException(status_code=400, error_code=exc.code, detail=exc.message)

    duration_s = float(getattr(canonical, "duration_seconds", 0.0) or 0.0)
    async with concurrency_manager.acquire_slot():
        canonical_report = await run_segmented_deepfake_inference(
            windows=windows,
            request_id=req_id,
            audio_metadata={
                "total_duration_seconds": duration_s,
                "window_duration_seconds": float(settings.ws_default_window_duration_seconds),
                "sample_rate": 16000,
                "channels": 1,
                "audio_format": "pcm_s16le",
            },
        )

    if principal.is_firebase:
        verdict = canonical_report.get("final_verdict") or {}
        report_id = await persist_user_report(
            request,
            principal,
            session_id=req_id,
            analysis_result={"task": "deepfake_detection", **canonical_report},
            risk_level=str(verdict.get("risk_level", "")),
        )
        if report_id:
            http_response.headers["X-Report-ID"] = report_id

    return DeepfakeDetectionResponse(
        success=True,
        task="deepfake_detection",
        result=canonical_report,
    )
