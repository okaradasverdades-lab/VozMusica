from __future__ import annotations

import json
import shutil
import uuid
from pathlib import Path
from typing import List

from fastapi import APIRouter, File, Form, HTTPException, Request, UploadFile
from fastapi.responses import FileResponse

from app.capabilities import detect_capabilities
from app.schemas import ConversionJob, ConversionOptions, JobStatus

router = APIRouter(prefix="/api/v1/jobs", tags=["jobs"])

ARTIFACT_MAP = {
    "original": ("original_wav", "audio/wav", "original.wav"),
    "vocals_original": ("vocals_original_wav", "audio/wav", "vocals_original.wav"),
    "instrumental": ("instrumental_wav", "audio/wav", "instrumental.wav"),
    "vocals_converted": ("vocals_converted_wav", "audio/wav", "vocals_converted.wav"),
    "wav_24": ("mixed_wav_24", "audio/wav", "vozmusica_master_24bit.wav"),
    "wav_16": ("mixed_wav_16", "audio/wav", "vozmusica_master_16bit.wav"),
    "mp3_320": ("mixed_mp3_320", "audio/mpeg", "vozmusica_master_320kbps.mp3"),
    "f0": ("f0_contour_json", "application/json", "f0_contour.json"),
}


@router.get("", response_model=List[ConversionJob])
def list_jobs(request: Request) -> List[ConversionJob]:
    return request.app.state.store.list_jobs()


@router.post("", response_model=ConversionJob, status_code=202)
async def create_job(
    request: Request,
    voice_id: str = Form(...),
    options_json: str = Form(default="{}"),
    song_file: UploadFile = File(...),
) -> ConversionJob:
    settings = request.app.state.settings
    store = request.app.state.store
    orchestrator = request.app.state.orchestrator

    voice = store.get_voice(voice_id)
    if not voice:
        raise HTTPException(status_code=404, detail="Perfil de voz não encontrado.")

    caps = detect_capabilities(settings)
    if not caps.ffmpeg_available:
        raise HTTPException(
            status_code=503,
            detail="FFmpeg não está disponível no servidor.",
        )

    try:
        options = ConversionOptions.model_validate(json.loads(options_json or "{}"))
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=f"Opções de conversão inválidas: {exc}") from exc

    job_id = uuid.uuid4().hex
    job_dir = settings.jobs_dir / job_id
    job_dir.mkdir(parents=True, exist_ok=True)

    ext = Path(song_file.filename or "music.mp3").suffix or ".mp3"
    upload_path = job_dir / f"upload{ext}"
    with upload_path.open("wb") as out:
        shutil.copyfileobj(song_file.file, out)

    max_bytes = settings.max_upload_mb * 1024 * 1024
    if upload_path.stat().st_size > max_bytes:
        shutil.rmtree(job_dir, ignore_errors=True)
        raise HTTPException(
            status_code=413,
            detail=f"Arquivo excede o limite de {settings.max_upload_mb} MB.",
        )

    job = ConversionJob(
        job_id=job_id,
        voice_id=voice_id,
        original_filename=song_file.filename or upload_path.name,
        status=JobStatus.QUEUED,
        progress=0.0,
        stage_message="Na fila para processamento...",
        options=options,
    )
    store.save_job(job)

    orchestrator.start_job(job_id, upload_path)
    return job


@router.get("/{job_id}", response_model=ConversionJob)
def get_job(job_id: str, request: Request) -> ConversionJob:
    job = request.app.state.store.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="Tarefa de conversão não encontrada.")
    return job


@router.post("/{job_id}/cancel", response_model=ConversionJob)
def cancel_job(job_id: str, request: Request) -> ConversionJob:
    store = request.app.state.store
    job = store.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="Tarefa de conversão não encontrada.")
    request.app.state.orchestrator.cancel(job_id)
    if job.status not in (JobStatus.COMPLETED, JobStatus.FAILED, JobStatus.CANCELLED):
        job.status = JobStatus.CANCELLED
        job.stage_message = "Cancelamento solicitado pelo usuário."
        store.save_job(job)
    return job


@router.get("/{job_id}/artifacts/{artifact_name}")
def download_artifact(job_id: str, artifact_name: str, request: Request):
    job = request.app.state.store.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="Tarefa não encontrada.")
    if artifact_name not in ARTIFACT_MAP:
        raise HTTPException(
            status_code=400,
            detail=f"Artefato inválido. Use um de: {', '.join(ARTIFACT_MAP.keys())}",
        )
    attr_name, media_type, download_name = ARTIFACT_MAP[artifact_name]
    file_path = getattr(job.artifacts, attr_name, None)
    if not file_path or not Path(file_path).exists():
        raise HTTPException(status_code=404, detail=f"Artefato '{artifact_name}' ainda não disponível.")
    stem = Path(job.original_filename).stem.replace(" ", "_")
    return FileResponse(
        path=file_path,
        media_type=media_type,
        filename=f"{stem}_{download_name}",
    )


@router.delete("/{job_id}")
def delete_job(job_id: str, request: Request) -> dict:
    settings = request.app.state.settings
    store = request.app.state.store
    deleted = store.delete_job(job_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="Tarefa não encontrada.")
    job_dir = settings.jobs_dir / job_id
    if job_dir.exists():
        shutil.rmtree(job_dir, ignore_errors=True)
    return {"deleted": True, "job_id": job_id}
