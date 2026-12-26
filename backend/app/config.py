from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path


@dataclass(frozen=True)
class Settings:
    data_dir: Path = field(
        default_factory=lambda: Path(os.getenv("VOZMUSICA_DATA_DIR", "./data")).resolve()
    )
    models_dir: Path = field(
        default_factory=lambda: Path(os.getenv("VOZMUSICA_MODELS_DIR", "./models")).resolve()
    )
    separator_model: str = field(
        default_factory=lambda: os.getenv("VOZMUSICA_SEPARATOR_MODEL", "htdemucs_ft")
    )
    f0_method: str = field(
        default_factory=lambda: os.getenv("VOZMUSICA_F0_METHOD", "rmvpe")
    )
    conversion_engine: str = field(
        default_factory=lambda: os.getenv("VOZMUSICA_CONVERSION_ENGINE", "rvc_v2")
    )
    device: str = field(default_factory=lambda: os.getenv("VOZMUSICA_DEVICE", "auto"))
    max_upload_mb: int = field(
        default_factory=lambda: int(os.getenv("VOZMUSICA_MAX_UPLOAD_MB", "250"))
    )
    sample_rate: int = field(
        default_factory=lambda: int(os.getenv("VOZMUSICA_SAMPLE_RATE", "44100"))
    )
    mp3_bitrate: str = field(
        default_factory=lambda: os.getenv("VOZMUSICA_MP3_BITRATE", "320k")
    )
    wav_subtype: str = field(
        default_factory=lambda: os.getenv("VOZMUSICA_WAV_SUBTYPE", "PCM_24")
    )
    api_key: str = field(default_factory=lambda: os.getenv("VOZMUSICA_API_KEY", ""))
    allowed_origins: str = field(
        default_factory=lambda: os.getenv("VOZMUSICA_ALLOWED_ORIGINS", "*")
    )

    @property
    def voices_dir(self) -> Path:
        return self.data_dir / "voices"

    @property
    def jobs_dir(self) -> Path:
        return self.data_dir / "jobs"

    @property
    def rvc_models_dir(self) -> Path:
        return self.models_dir / "rvc"

    @property
    def hubert_dir(self) -> Path:
        return self.models_dir / "hubert"

    @property
    def rmvpe_dir(self) -> Path:
        return self.models_dir / "rmvpe"

    @property
    def demucs_dir(self) -> Path:
        return self.models_dir / "demucs"

    def ensure_dirs(self) -> None:
        for path in (
            self.data_dir,
            self.voices_dir,
            self.jobs_dir,
            self.models_dir,
            self.rvc_models_dir,
            self.hubert_dir,
            self.rmvpe_dir,
            self.demucs_dir,
        ):
            path.mkdir(parents=True, exist_ok=True)


def get_settings() -> Settings:
    settings = Settings()
    settings.ensure_dirs()
    return settings
