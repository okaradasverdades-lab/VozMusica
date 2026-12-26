from __future__ import annotations

import shutil
import uuid
from pathlib import Path
from typing import List

from fastapi import APIRouter, File, HTTPException, Request, UploadFile

from app.pipeline.voice_profile import analyze_and_prepare_voice_sample
from app.schemas import CreateVoiceRequest, VoiceProfile, VoiceStatus

router = APIRouter(prefix="/api/v1/voices", tags=["voices"])


@router.get("", response_model=List[VoiceProfile])
def list_voices(request: Request) -> List[VoiceProfile]:
    return request.app.state.store.list_voices()


@router.post("", response_model=VoiceProfile, status_code=201)
def create_voice(payload: CreateVoiceRequest, request: Request) -> VoiceProfile:
    settings = request.app.state.settings
    store = request.app.state.store

    voice_id = uuid.uuid4().hex
    voice_dir = settings.voices_dir / voice_id
    (voice_dir / "samples").mkdir(parents=True, exist_ok=True)

    voice = VoiceProfile(
        voice_id=voice_id,
        name=payload.name.strip(),
        status=VoiceStatus.COLLECTING,
    )
    return store.save_voice(voice)


@router.get("/{voice_id}", response_model=VoiceProfile)
def get_voice(voice_id: str, request: Request) -> VoiceProfile:
    voice = request.app.state.store.get_voice(voice_id)
    if not voice:
        raise HTTPException(status_code=404, detail="Perfil de voz não encontrado.")
    return voice


@router.post("/{voice_id}/samples", response_model=VoiceProfile)
async def upload_voice_sample(
    voice_id: str,
    request: Request,
    file: UploadFile = File(...),
) -> VoiceProfile:
    settings = request.app.state.settings
    store = request.app.state.store
    voice = store.get_voice(voice_id)
    if not voice:
        raise HTTPException(status_code=404, detail="Perfil de voz não encontrado.")

    sample_id = uuid.uuid4().hex[:12]
    samples_dir = settings.voices_dir / voice_id / "samples"
    samples_dir.mkdir(parents=True, exist_ok=True)

    suffix = Path(file.filename or "sample.wav").suffix or ".wav"
    raw_path = samples_dir / f"{sample_id}_upload{suffix}"
    clean_wav = samples_dir / f"{sample_id}_clean.wav"

    with raw_path.open("wb") as out:
        shutil.copyfileobj(file.file, out)

    try:
        info, _ = analyze_and_prepare_voice_sample(
            input_path=raw_path,
            clean_output_wav=clean_wav,
            sample_id=sample_id,
            original_filename=file.filename or raw_path.name,
            target_sr=settings.sample_rate,
        )
    except Exception as exc:  # noqa: BLE001
        raw_path.unlink(missing_ok=True)
        raise HTTPException(status_code=400, detail=f"Falha ao analisar áudio vocal: {exc}") from exc
    finally:
        raw_path.unlink(missing_ok=True)

    voice.samples.append(info)
    voice.sample_count = len(voice.samples)
    voice.total_duration_sec = round(sum(s.duration_sec for s in voice.samples), 3)
    return store.save_voice(voice)


@router.post("/{voice_id}/model", response_model=VoiceProfile)
async def upload_rvc_model(
    voice_id: str,
    request: Request,
    model_file: UploadFile = File(...),
    index_file: UploadFile | None = File(default=None),
) -> VoiceProfile:
    """Attach a real trained RVC v2 checkpoint (.pth or .onnx) and optional FAISS .index file."""
    settings = request.app.state.settings
    store = request.app.state.store
    voice = store.get_voice(voice_id)
    if not voice:
        raise HTTPException(status_code=404, detail="Perfil de voz não encontrado.")

    ext = Path(model_file.filename or "").suffix.lower()
    if ext not in (".pth", ".onnx"):
        raise HTTPException(
            status_code=400,
            detail="Formato inválido. Envie um modelo RVC (.pth) ou exportado em ONNX (.onnx).",
        )

    voice_dir = settings.voices_dir / voice_id / "model"
    voice_dir.mkdir(parents=True, exist_ok=True)

    model_dst = voice_dir / f"voice_model{ext}"
    with model_dst.open("wb") as out:
        shutil.copyfileobj(model_file.file, out)

    voice.model_path = str(model_dst)
    voice.has_rvc_model = True

    if index_file is not None and index_file.filename:
        idx_dst = voice_dir / "voice_model.index"
        with idx_dst.open("wb") as out:
            shutil.copyfileobj(index_file.file, out)
        voice.index_path = str(idx_dst)
        voice.has_faiss_index = True

    voice.status = VoiceStatus.READY
    voice.error_message = None
    return store.save_voice(voice)


@router.delete("/{voice_id}")
def delete_voice(voice_id: str, request: Request) -> dict:
    settings = request.app.state.settings
    store = request.app.state.store
    deleted = store.delete_voice(voice_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="Perfil de voz não encontrado.")
    voice_dir = settings.voices_dir / voice_id
    if voice_dir.exists():
        shutil.rmtree(voice_dir, ignore_errors=True)
    return {"deleted": True, "voice_id": voice_id}
