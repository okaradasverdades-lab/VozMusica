from __future__ import annotations

from fastapi import APIRouter, Request

from app import __version__
from app.capabilities import detect_capabilities
from app.schemas import EngineCapabilities

router = APIRouter(prefix="/api/v1", tags=["system"])


@router.get("/health")
def health() -> dict:
    return {"status": "ok", "service": "vozmusica-ai-engine", "version": __version__}


@router.get("/capabilities", response_model=EngineCapabilities)
def capabilities(request: Request) -> EngineCapabilities:
    return detect_capabilities(request.app.state.settings)
