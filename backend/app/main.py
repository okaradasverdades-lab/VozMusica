from __future__ import annotations

import logging

from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app import __version__
from app.config import Settings, get_settings
from app.pipeline.orchestrator import PipelineOrchestrator
from app.routers import jobs, system, voices
from app.storage import LocalStore

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
)


def create_app(settings: Settings | None = None) -> FastAPI:
    cfg = settings or get_settings()
    cfg.ensure_dirs()

    app = FastAPI(
        title="VozMusica AI Voice Conversion API",
        version=__version__,
        description=(
            "Motor real de conversão de voz musical: separação neural (Demucs), "
            "extração de pitch (RMVPE/CREPE/pYIN/YIN), conversão RVC v2/ONNX, "
            "recombinação fiel ao instrumental original e exportação MP3 320k / WAV 24-bit."
        ),
    )

    app.state.settings = cfg
    app.state.store = LocalStore(cfg.data_dir)
    app.state.orchestrator = PipelineOrchestrator(cfg, app.state.store)

    origins = [o.strip() for o in cfg.allowed_origins.split(",") if o.strip()] or ["*"]
    app.add_middleware(
        CORSMiddleware,
        allow_origins=origins,
        allow_credentials=False,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    if cfg.api_key:
        @app.middleware("http")
        async def api_key_guard(request: Request, call_next):
            if request.url.path in ("/api/v1/health", "/docs", "/openapi.json"):
                return await call_next(request)
            provided = request.headers.get("X-API-Key") or ""
            if provided != cfg.api_key:
                return JSONResponse(status_code=401, content={"detail": "API key inválida."})
            return await call_next(request)

    app.include_router(system.router)
    app.include_router(voices.router)
    app.include_router(jobs.router)
    return app


app = create_app()
