"""API v1 router aggregating detection, risk assessment, and combined analysis."""

from fastapi import APIRouter
from app.api.v1.routes.analysis import router as analysis_router
from app.api.v1.routes.detection import router as detection_router
from app.api.v1.routes.risk_assessment import router as risk_assessment_router

router = APIRouter()
router.include_router(detection_router)
router.include_router(risk_assessment_router)
router.include_router(analysis_router)
