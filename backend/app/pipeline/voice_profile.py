from __future__ import annotations

from pathlib import Path
from typing import List, Tuple

import numpy as np

from app.pipeline.audio_io import convert_to_wav, read_audio, write_wav
from app.schemas import VoiceSampleInfo

EPS = 1e-12


def _rms_dbfs(signal: np.ndarray) -> float:
    rms = float(np.sqrt(np.mean(np.square(signal)) + EPS))
    return float(20.0 * np.log10(max(rms, EPS)))


def _peak_dbfs(signal: np.ndarray) -> float:
    peak = float(np.max(np.abs(signal)) + EPS)
    return float(20.0 * np.log10(max(peak, EPS)))


def _estimate_snr_db(mono: np.ndarray, sample_rate: int, frame_ms: float = 25.0) -> float:
    """Estimate speech/vocal SNR by comparing active RMS frames vs noise floor percentile."""
    frame_len = max(1, int(sample_rate * frame_ms / 1000.0))
    n_frames = len(mono) // frame_len
    if n_frames < 4:
        return 0.0
    frames = mono[: n_frames * frame_len].reshape(n_frames, frame_len)
    frame_rms = np.sqrt(np.mean(np.square(frames), axis=1) + EPS)
    noise_floor = float(np.percentile(frame_rms, 15))
    speech_level = float(np.percentile(frame_rms, 90))
    if speech_level <= noise_floor + EPS:
        return 0.0
    return float(20.0 * np.log10(max(speech_level, EPS) / max(noise_floor, EPS)))


def trim_silence_vad(
    mono: np.ndarray,
    sample_rate: int,
    threshold_db: float = -42.0,
    frame_ms: float = 25.0,
    pad_ms: float = 120.0,
) -> np.ndarray:
    """Trim leading/trailing silence and collapse overly long pauses using RMS energy VAD."""
    frame_len = max(1, int(sample_rate * frame_ms / 1000.0))
    n_frames = len(mono) // frame_len
    if n_frames == 0:
        return mono
    frames = mono[: n_frames * frame_len].reshape(n_frames, frame_len)
    rms_db = 20.0 * np.log10(np.sqrt(np.mean(np.square(frames), axis=1) + EPS) + EPS)
    active = np.where(rms_db > threshold_db)[0]
    if active.size == 0:
        return np.array([], dtype=np.float32)

    pad_frames = max(1, int(pad_ms / frame_ms))
    kept_chunks: List[np.ndarray] = []
    start = max(0, int(active[0]) - pad_frames)
    end = min(n_frames, int(active[0]) + pad_frames + 1)

    for idx in active[1:]:
        f_start = max(0, int(idx) - pad_frames)
        f_end = min(n_frames, int(idx) + pad_frames + 1)
        if f_start <= end:
            end = max(end, f_end)
        else:
            kept_chunks.append(mono[start * frame_len : end * frame_len])
            start, end = f_start, f_end
    kept_chunks.append(mono[start * frame_len : end * frame_len])
    return np.concatenate(kept_chunks).astype(np.float32)


def normalize_for_training(mono: np.ndarray, target_peak_dbfs: float = -1.0) -> np.ndarray:
    peak = float(np.max(np.abs(mono)))
    if peak < 1e-6:
        return mono
    target = float(10.0 ** (target_peak_dbfs / 20.0))
    return (mono * (target / peak)).astype(np.float32)


def analyze_and_prepare_voice_sample(
    input_path: Path,
    clean_output_wav: Path,
    sample_id: str,
    original_filename: str,
    target_sr: int = 44100,
) -> Tuple[VoiceSampleInfo, Path]:
    """
    Validate a user voice recording (duration, SNR, clipping, loudness),
    trim silence, normalize peak to -1 dBFS, and save mono WAV for training/inference.
    """
    raw_wav = clean_output_wav.with_suffix(".raw.wav")
    convert_to_wav(input_path, raw_wav, sample_rate=target_sr, channels=1, subtype="PCM_24")

    data, sr = read_audio(raw_wav)
    mono = data[:, 0]
    raw_wav.unlink(missing_ok=True)

    duration_sec = len(mono) / float(sr)
    rms_db = _rms_dbfs(mono)
    peak_db = _peak_dbfs(mono)
    clipping_ratio = float(np.mean(np.abs(mono) >= 0.99))
    snr_db = _estimate_snr_db(mono, sr)

    warnings: List[str] = []
    if duration_sec < 3.0:
        warnings.append("Gravação muito curta (< 3s). Grave frases mais longas para melhor timbre.")
    if rms_db < -34.0:
        warnings.append("Volume muito baixo. Aproxime-se do microfone.")
    if clipping_ratio > 0.005:
        warnings.append("Distorção detectada (clipping). Afaste-se um pouco ou reduza o ganho.")
    if snr_db < 15.0:
        warnings.append("Ruído de fundo detectado. Prefira um ambiente silencioso.")

    trimmed = trim_silence_vad(mono, sr)
    if trimmed.size == 0:
        warnings.append("Nenhum som vocal detectado após remoção de silêncio.")
        prepared = mono
    else:
        prepared = normalize_for_training(trimmed, target_peak_dbfs=-1.0)

    write_wav(clean_output_wav, prepared, sr, subtype="PCM_24")

    quality_ok = (
        duration_sec >= 2.0
        and trimmed.size > 0
        and clipping_ratio <= 0.02
        and rms_db >= -42.0
    )

    info = VoiceSampleInfo(
        sample_id=sample_id,
        filename=original_filename,
        duration_sec=round(len(prepared) / float(sr), 3),
        sample_rate=sr,
        channels=1,
        rms_dbfs=round(rms_db, 2),
        peak_dbfs=round(peak_db, 2),
        clipping_ratio=round(clipping_ratio, 5),
        snr_db=round(snr_db, 2),
        quality_ok=quality_ok,
        warnings=warnings,
    )
    return info, clean_output_wav
