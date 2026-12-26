from __future__ import annotations

import json
import threading
from pathlib import Path
from typing import Dict, List, Optional

from app.schemas import ConversionJob, VoiceProfile, utc_now_iso


class LocalStore:
    """Thread-safe JSON-backed repository for voice profiles and conversion jobs."""

    def __init__(self, data_dir: Path) -> None:
        self._data_dir = data_dir
        self._voices_file = data_dir / "voices.json"
        self._jobs_file = data_dir / "jobs.json"
        self._lock = threading.RLock()
        self._data_dir.mkdir(parents=True, exist_ok=True)
        self._voices: Dict[str, VoiceProfile] = self._load(self._voices_file, VoiceProfile)
        self._jobs: Dict[str, ConversionJob] = self._load(self._jobs_file, ConversionJob)

    @staticmethod
    def _load(path: Path, model_cls):
        if not path.exists():
            return {}
        try:
            raw = json.loads(path.read_text(encoding="utf-8"))
            return {k: model_cls.model_validate(v) for k, v in raw.items()}
        except (OSError, ValueError):
            return {}

    def _save(self, path: Path, data: dict) -> None:
        tmp = path.with_suffix(".tmp")
        serializable = {k: v.model_dump(mode="json") for k, v in data.items()}
        tmp.write_text(json.dumps(serializable, indent=2, ensure_ascii=False), encoding="utf-8")
        tmp.replace(path)

    # Voices
    def save_voice(self, voice: VoiceProfile) -> VoiceProfile:
        with self._lock:
            voice.updated_at = utc_now_iso()
            self._voices[voice.voice_id] = voice
            self._save(self._voices_file, self._voices)
            return voice

    def get_voice(self, voice_id: str) -> Optional[VoiceProfile]:
        with self._lock:
            return self._voices.get(voice_id)

    def list_voices(self) -> List[VoiceProfile]:
        with self._lock:
            return sorted(self._voices.values(), key=lambda v: v.created_at, reverse=True)

    def delete_voice(self, voice_id: str) -> bool:
        with self._lock:
            if voice_id in self._voices:
                del self._voices[voice_id]
                self._save(self._voices_file, self._voices)
                return True
            return False

    # Jobs
    def save_job(self, job: ConversionJob) -> ConversionJob:
        with self._lock:
            job.updated_at = utc_now_iso()
            self._jobs[job.job_id] = job
            self._save(self._jobs_file, self._jobs)
            return job

    def get_job(self, job_id: str) -> Optional[ConversionJob]:
        with self._lock:
            return self._jobs.get(job_id)

    def list_jobs(self) -> List[ConversionJob]:
        with self._lock:
            return sorted(self._jobs.values(), key=lambda j: j.created_at, reverse=True)

    def delete_job(self, job_id: str) -> bool:
        with self._lock:
            if job_id in self._jobs:
                del self._jobs[job_id]
                self._save(self._jobs_file, self._jobs)
                return True
            return False
