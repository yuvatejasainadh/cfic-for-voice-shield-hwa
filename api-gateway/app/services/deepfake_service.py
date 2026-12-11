"""Deepfake detection service wrapping PellaV2 inference."""

from typing import Any
from app.core.errors import CFICException
from app.schemas.v1_endpoints import DeepfakeDetectionResult
from app.services.cfic_client import LegacyPellaClient


class DeepfakeService:
    """Executes audio deepfake detection using the existing PellaV2 client."""

    def __init__(self, pella_client: LegacyPellaClient | None = None):
        self.pella_client = pella_client or LegacyPellaClient()

    async def detect(
        self,
        audio: bytes,
        filename: str = "audio.wav",
        content_type: str = "audio/wav",
        request_id: str | None = None,
    ) -> DeepfakeDetectionResult:
        """Run PellaV2 deepfake detection only (no risk assessment, no combined orchestrator)."""
        res: dict[str, Any] = await self.pella_client.predict(
            audio=audio,
            filename=filename,
            content_type=content_type,
        )

        status = res.get("status", "error")
        if status == "timeout":
            raise CFICException(
                status_code=504,
                error_code="INFERENCE_TIMEOUT",
                detail=res.get("error") or "PellaV2 inference request timed out",
            )
        if status != "success":
            raise CFICException(
                status_code=503,
                error_code="MODEL_SERVICE_UNAVAILABLE",
                detail=res.get("error") or "PellaV2 model service is unavailable",
            )

        raw_prediction = str(res.get("prediction") or "INCONCLUSIVE").upper()
        if raw_prediction in ("FAKE", "SPOOF"):
            label = "FAKE"
            is_deepfake = True
        elif raw_prediction in ("GENUINE", "BONAFIDE", "REAL"):
            label = "GENUINE"
            is_deepfake = False
        else:
            label = "INCONCLUSIVE"
            is_deepfake = False

        raw_score = res.get("score")
        confidence = float(raw_score) if raw_score is not None else 0.0
        confidence = max(0.0, min(1.0, round(confidence, 4)))

        return DeepfakeDetectionResult(
            label=label,
            confidence=confidence,
            is_deepfake=is_deepfake,
        )


deepfake_service = DeepfakeService()
