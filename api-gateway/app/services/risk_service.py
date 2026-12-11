"""Application-level conversational risk assessment service (internal RIAS-Gemma integration).

Evaluates conversational transcripts via the internal model-rias-gemma microservice
to produce a strict categorical risk: LOW, MEDIUM, or HIGH.
"""

import time
from typing import Any
import httpx
from app.core.config import settings
from app.schemas.analysis import RiskLevel


class RiskService:
    """Service governing semantic fraud risk assessment via internal RIAS-Gemma."""

    def __init__(
        self,
        base_url: str | None = None,
        timeout: float | None = None,
    ):
        raw_url = base_url if base_url is not None else settings.rias_service_url
        self.base_url = raw_url.rstrip("/") if raw_url else ""
        self.timeout = timeout if timeout is not None else settings.rias_timeout_seconds

    async def assess_transcript(
        self,
        transcript: str,
        language: str = "en",
        session_id: str | None = None,
        chunk_index: int = 0,
        base_url: str | None = None,
        timeout: float | None = None,
    ) -> dict[str, Any]:
        """Assess transcript risk via the internal RIAS-Gemma microservice (/v1/assess).

        Safety Guarantee:
        If the RIAS-Gemma call fails, times out, or produces unparseable/unknown risk levels,
        this function returns status='error' or 'timeout' and risk_level=None. It NEVER assumes LOW.
        """
        start = time.perf_counter()

        clean_text = (transcript or "").strip()
        if not clean_text:
            return {
                "status": "skipped",
                "risk_level": None,
                "reason": "Empty transcript",
                "error": None,
                "latency_ms": 0.0,
            }

        url = (base_url if base_url is not None else self.base_url).rstrip("/")
        to = timeout if timeout is not None else self.timeout

        if not url:
            return {
                "status": "not_configured",
                "risk_level": None,
                "reason": None,
                "error": "RIAS-Gemma service URL is not configured",
                "latency_ms": 0.0,
            }

        endpoint = f"{url}/v1/assess"
        payload = {
            "job_id": session_id or "unknown",
            "chunk_index": chunk_index,
            "language": language,
            "transcript": clean_text,
        }

        try:
            async with httpx.AsyncClient(timeout=to) as client:
                response = await client.post(endpoint, json=payload)
                elapsed_ms = round((time.perf_counter() - start) * 1000, 2)

                if response.status_code != 200:
                    return {
                        "status": "error",
                        "risk_level": None,
                        "reason": None,
                        "error": f"RIAS-Gemma returned HTTP {response.status_code}",
                        "latency_ms": elapsed_ms,
                    }

                data = response.json()
                raw_risk = str(data.get("risk_level") or "").upper()
                if raw_risk not in ("LOW", "MEDIUM", "HIGH"):
                    return {
                        "status": "error",
                        "risk_level": None,
                        "reason": None,
                        "error": data.get("failure_reason") or f"Invalid risk_level from RIAS-Gemma: {raw_risk}",
                        "latency_ms": elapsed_ms,
                    }

                return {
                    "status": "success",
                    "risk_level": RiskLevel(raw_risk),
                    "reason": data.get("reason") or f"RIAS-Gemma classified risk as {raw_risk}",
                    "error": None,
                    "latency_ms": elapsed_ms,
                }
        except httpx.TimeoutException:
            elapsed_ms = round((time.perf_counter() - start) * 1000, 2)
            return {
                "status": "timeout",
                "risk_level": None,
                "reason": None,
                "error": "RIAS-Gemma request timed out",
                "latency_ms": elapsed_ms,
            }
        except Exception as exc:
            elapsed_ms = round((time.perf_counter() - start) * 1000, 2)
            return {
                "status": "error",
                "risk_level": None,
                "reason": None,
                "error": f"RIAS-Gemma request failed: {type(exc).__name__}",
                "latency_ms": elapsed_ms,
            }


risk_service = RiskService()
