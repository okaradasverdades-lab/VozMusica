from __future__ import annotations

from datetime import datetime, timezone
from enum import Enum
from typing import Dict, List, Optional

from pydantic import BaseModel, Field


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


class VoiceStatus(str, Enum):
    COLLECTING = "collecting"
    TRAINING = "training"
    READY = "ready"
    ERROR = "error"


class JobStatus(str, Enum):
    QUEUED = "queued"
    VALIDATING = "validating"
    SEPARATING = "separating"
    EXTRACTING_PITCH = "extracting_pitch"
    CONVERTING_VOICE = "converting_voice"
    RECOMBINING = "recombining"
    EXPORTING = "exporting"
    COMPLETED = "completed"
    FAILED = "failed"
    CANCELLED = "cancelled"


class ExportFormat(str, Enum):
    MP3_320 = "mp3_320"
    WAV_24 = "wav_24"
    WAV_16 = "wav_16"


class VoiceSampleInfo(BaseModel):
    sample_id: str
    filename: str
    duration_sec: float
    sample_rate: int
    channels: int
    rms_dbfs: float
    peak_dbfs: float
    clipping_ratio: float
    snr_db: float
    quality_ok: bool
    warnings: List[str] = Field(default_factory=list)
    uploaded_at: str = Field(default_factory=utc_now_iso)


class VoiceProfile(BaseModel):
    voice_id: str
    name: str
    status: VoiceStatus = VoiceStatus.COLLECTING
    total_duration_sec: float = 0.0
    sample_count: int = 0
    samples: List[VoiceSampleInfo] = Field(default_factory=list)
    has_rvc_model: bool = False
    has_faiss_index: bool = False
    model_path: Optional[str] = None
    index_path: Optional[str] = None
    recommended_pitch_shift: int = 0
    error_message: Optional[str] = None
    created_at: str = Field(default_factory=utc_now_iso)
    updated_at: str = Field(default_factory=utc_now_iso)


class CreateVoiceRequest(BaseModel):
    name: str = Field(..., min_length=2, max_length=64)


class ConversionOptions(BaseModel):
    pitch_shift: int = Field(default=0, ge=-24, le=24)
    index_rate: float = Field(default=0.75, ge=0.0, le=1.0)
    filter_radius: int = Field(default=3, ge=0, le=7)
    rms_mix_rate: float = Field(default=0.25, ge=0.0, le=1.0)
    protect_voiceless: float = Field(default=0.33, ge=0.0, le=0.5)
    f0_method: str = Field(default="rmvpe")
    separator_model: str = Field(default="htdemucs_ft")
    export_formats: List[ExportFormat] = Field(
        default_factory=lambda: [ExportFormat.MP3_320, ExportFormat.WAV_24]
    )
    vocal_gain_db: float = Field(default=0.0, ge=-12.0, le=12.0)
    preserve_reverb: bool = Field(default=True)


class JobArtifacts(BaseModel):
    original_wav: Optional[str] = None
    vocals_original_wav: Optional[str] = None
    instrumental_wav: Optional[str] = None
    vocals_converted_wav: Optional[str] = None
    mixed_wav_24: Optional[str] = None
    mixed_wav_16: Optional[str] = None
    mixed_mp3_320: Optional[str] = None
    f0_contour_json: Optional[str] = None


class ConversionJob(BaseModel):
    job_id: str
    voice_id: str
    original_filename: str
    duration_sec: float = 0.0
    sample_rate: int = 44100
    status: JobStatus = JobStatus.QUEUED
    progress: float = 0.0
    stage_message: str = "Aguardando processamento..."
    engine_used: Optional[str] = None
    options: ConversionOptions = Field(default_factory=ConversionOptions)
    artifacts: JobArtifacts = Field(default_factory=JobArtifacts)
    metrics: Dict[str, float] = Field(default_factory=dict)
    error_code: Optional[str] = None
    error_message: Optional[str] = None
    created_at: str = Field(default_factory=utc_now_iso)
    updated_at: str = Field(default_factory=utc_now_iso)


class EngineCapabilities(BaseModel):
    api_version: str
    device: str
    gpu_available: bool
    gpu_name: Optional[str] = None
    ffmpeg_available: bool
    separator_available: bool
    separator_engines: List[str]
    f0_engines: List[str]
    conversion_engines: List[str]
    hubert_ready: bool
    rmvpe_ready: bool
    faiss_available: bool
    rvc_ready: bool
    missing_components: List[str]
    ready_for_full_conversion: bool
    setup_command: str = "python3 scripts/setup_models.py"
