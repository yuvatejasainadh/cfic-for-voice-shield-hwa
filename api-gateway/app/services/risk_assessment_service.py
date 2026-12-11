"""Risk assessment service wrapping internal LID -> ASR -> RIAS-Gemma (no PellaV2)."""

from typing import Any
from app.core.errors import CFICException
from app.schemas.analysis import RiskLevel
from app.schemas.v1_endpoints import DeepfakeEvidenceInput, RiskAssessmentResult
from app.services.audio_service import audio_service
from app.services.cfic_client import CFICInferenceClient, cfic_client
from app.services.risk_service import RiskService, risk_service

_RISK_LEVEL_SCORES: dict[RiskLevel, int] = {
    RiskLevel.LOW: 15,
    RiskLevel.MEDIUM: 55,
    RiskLevel.HIGH: 87,
}

_SUPPORTED_LANGUAGES = {"en", "te", "hi"}


class RiskAssessmentService:
    """Executes standalone conversational risk assessment without invoking PellaV2."""

    def __init__(
        self,
        rias_service: RiskService | None = None,
        cloud_client: CFICInferenceClient | None = None,
    ):
        self.rias_service = rias_service or risk_service
        self.cloud_client = cloud_client or cfic_client

    async def assess_audio(
        self,
        audio: bytes,
        filename: str = "audio.wav",
        content_type: str = "audio/wav",
        request_id: str | None = None,
    ) -> RiskAssessmentResult:
        """Run 5s-chunked Vakgyata LID -> Language-specific ASR -> RIAS-Gemma, strictly skipping PellaV2."""
        chunks = audio_service.slice_into_5s_chunks(
            audio_bytes=audio,
            filename=filename,
            content_type=content_type,
            chunk_duration_s=5.0,
        )

        chunk_responses: list[dict[str, Any]] = []
        for chunk in chunks:
            res = await self.cloud_client.run_inference(
                audio=chunk["audio_bytes"],
                filename=chunk["filename"],
                content_type=chunk["content_type"],
                request_id=request_id,
                chunk_index=chunk["chunk_index"],
                timestamp_start_s=chunk["start_seconds"],
                timestamp_end_s=chunk["end_seconds"],
                skip_spoof=True,
            )
            chunk_responses.append(res)

        if any(r.get("status") == "timeout" for r in chunk_responses):
            raise CFICException(
                status_code=504,
                error_code="RISK_ASSESSMENT_TIMEOUT",
                detail="Risk assessment pipeline timed out",
            )

        # Pick the highest-risk valid chunk (matching AnalysisOrchestrator aggregation)
        valid_results: list[tuple[RiskLevel, str, str]] = []
        for r in chunk_responses:
            lid = r.get("lid") or {}
            asr = r.get("transcription") or {}
            rias = r.get("rias") or {}
            lang = lid.get("language")
            text = (asr.get("text") or "").strip()
            raw_risk = str(rias.get("risk_level") or "").upper()
            if (
                lid.get("status") == "success"
                and lang in _SUPPORTED_LANGUAGES
                and asr.get("status") == "success"
                and text
                and rias.get("status") == "success"
                and raw_risk in ("LOW", "MEDIUM", "HIGH")
            ):
                valid_results.append((RiskLevel(raw_risk), lang, text))

        if valid_results:
            # Prefer HIGH > MEDIUM > LOW
            priority = {RiskLevel.HIGH: 3, RiskLevel.MEDIUM: 2, RiskLevel.LOW: 1}
            best_level, best_lang, best_text = max(valid_results, key=lambda x: priority[x[0]])
            return RiskAssessmentResult(
                risk_score=_RISK_LEVEL_SCORES[best_level],
                risk_level=best_level.value,
                indicators=[f"RIAS-Gemma classified risk as {best_level.value}"],
                language=best_lang,
                transcript=best_text,
            )

        # No chunk succeeded — surface explicit error from first chunk
        first = chunk_responses[0]
        lid = first.get("lid") or {}
        asr = first.get("transcription") or {}
        rias = first.get("rias") or {}
        detected_lang = lid.get("language")
        lid_status = lid.get("status", "error")
        asr_status = asr.get("status", "error")
        rias_status = rias.get("status", "error")

        if lid_status != "success" or detected_lang not in _SUPPORTED_LANGUAGES or asr_status == "unsupported_language":
            raise CFICException(
                status_code=422,
                error_code="UNSUPPORTED_OR_UNCERTAIN_LANGUAGE",
                detail=f"Language identification returned '{detected_lang}' (status={lid_status}); supported: en, te, hi",
            )

        if asr_status != "success" or not (asr.get("text") or "").strip():
            raise CFICException(
                status_code=503,
                error_code="TRANSCRIPTION_FAILED",
                detail=f"ASR transcription failed (status={asr_status}, language={detected_lang})",
            )

        if rias_status == "timeout":
            raise CFICException(
                status_code=504,
                error_code="RISK_ASSESSMENT_TIMEOUT",
                detail=rias.get("failure_reason") or "RIAS-Gemma timed out",
            )

        raise CFICException(
            status_code=503,
            error_code="RISK_ENGINE_UNAVAILABLE",
            detail=rias.get("failure_reason") or f"RIAS-Gemma failed (status={rias_status})",
        )

    async def assess(
        self,
        transcript: str,
        deepfake_evidence: DeepfakeEvidenceInput | None = None,
    ) -> RiskAssessmentResult:
        """Assess conversational risk from transcript (preserved for unit/service reuse)."""
        clean_transcript = (transcript or "").strip()
        if not clean_transcript:
            raise CFICException(
                status_code=422,
                error_code="INVALID_RISK_ASSESSMENT_INPUT",
                detail="Transcript must not be empty",
            )

        res: dict[str, Any] = await self.rias_service.assess_transcript(clean_transcript)
        status = res.get("status", "error")

        if status == "timeout":
            raise CFICException(
                status_code=504,
                error_code="RISK_ASSESSMENT_TIMEOUT",
                detail=res.get("error") or "Risk Assessment Engine timed out",
            )
        if status != "success" or res.get("risk_level") is None:
            raise CFICException(
                status_code=503,
                error_code="RISK_ENGINE_UNAVAILABLE",
                detail=res.get("error") or "Risk Assessment Engine is unavailable",
            )

        risk_level_val = res["risk_level"]
        level = risk_level_val if isinstance(risk_level_val, RiskLevel) else RiskLevel(str(risk_level_val).upper())
        indicators: list[str] = []
        if res.get("reason"):
            indicators.append(str(res["reason"]).strip())
        if deepfake_evidence and deepfake_evidence.is_deepfake:
            indicators.append("Deepfake voice evidence reported")

        return RiskAssessmentResult(
            risk_score=_RISK_LEVEL_SCORES[level],
            risk_level=level.value,
            indicators=indicators,
        )


risk_assessment_service = RiskAssessmentService()
