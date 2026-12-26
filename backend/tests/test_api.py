from __future__ import annotations

import time
from pathlib import Path

import numpy as np
from fastapi.testclient import TestClient

from app.config import Settings
from app.main import create_app
from app.pipeline.audio_io import write_wav


def _make_wav_bytes(tmp_path: Path, name: str, freq: float = 330.0, duration: float = 2.5) -> Path:
    sr = 44100
    t = np.arange(int(sr * duration), dtype=np.float32) / float(sr)
    sig = (0.35 * np.sin(2.0 * np.pi * freq * t)).astype(np.float32)
    path = tmp_path / name
    write_wav(path, sig, sr, subtype="PCM_16")
    return path


def test_api_health_capabilities_and_voice_lifecycle(tmp_path: Path):
    settings = Settings(
        data_dir=tmp_path / "data",
        models_dir=tmp_path / "models",
    )
    app = create_app(settings)
    client = TestClient(app)

    # Health
    r = client.get("/api/v1/health")
    assert r.status_code == 200
    assert r.json()["status"] == "ok"

    # Capabilities honestly report missing Demucs/RVC weights in this dev box
    caps = client.get("/api/v1/capabilities")
    assert caps.status_code == 200
    caps_data = caps.json()
    assert caps_data["ffmpeg_available"] is True
    assert "yin_dsp" in caps_data["f0_engines"]
    assert caps_data["ready_for_full_conversion"] is False

    # Create voice
    v = client.post("/api/v1/voices", json={"name": "Minha Voz"})
    assert v.status_code == 201
    voice_id = v.json()["voice_id"]

    # Upload real WAV sample
    sample_path = _make_wav_bytes(tmp_path, "sample.wav", 220.0, 3.0)
    with sample_path.open("rb") as fh:
        up = client.post(
            f"/api/v1/voices/{voice_id}/samples",
            files={"file": ("sample.wav", fh, "audio/wav")},
        )
    assert up.status_code == 200
    assert up.json()["sample_count"] == 1
    assert up.json()["total_duration_sec"] > 2.5

    # Submit conversion job -> must honestly report ENGINE_NOT_READY (never fake audio!)
    song_path = _make_wav_bytes(tmp_path, "song.wav", 440.0, 2.0)
    with song_path.open("rb") as fh:
        job_resp = client.post(
            "/api/v1/jobs",
            data={"voice_id": voice_id, "options_json": "{}"},
            files={"song_file": ("song.wav", fh, "audio/wav")},
        )
    assert job_resp.status_code == 202
    job_id = job_resp.json()["job_id"]

    final_state = None
    for _ in range(30):
        poll = client.get(f"/api/v1/jobs/{job_id}").json()
        if poll["status"] in ("completed", "failed", "cancelled"):
            final_state = poll
            break
        time.sleep(0.1)

    assert final_state is not None
    assert final_state["status"] == "failed"
    assert final_state["error_code"] == "ENGINE_NOT_READY"

    # Cleanup
    assert client.delete(f"/api/v1/jobs/{job_id}").status_code == 200
    assert client.delete(f"/api/v1/voices/{voice_id}").status_code == 200
