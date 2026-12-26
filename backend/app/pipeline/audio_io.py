from __future__ import annotations

import json
import subprocess
from dataclasses import dataclass
from pathlib import Path
from typing import Tuple

import numpy as np
import soundfile as sf


class AudioIOError(RuntimeError):
    """Raised when FFmpeg/soundfile cannot decode or encode audio."""


@dataclass(frozen=True)
class AudioMetadata:
    duration_sec: float
    sample_rate: int
    channels: int
    codec_name: str
    bit_rate: int


def probe_audio(path: Path) -> AudioMetadata:
    if not path.exists():
        raise AudioIOError(f"Arquivo de áudio não encontrado: {path}")
    cmd = [
        "ffprobe",
        "-v",
        "error",
        "-select_streams",
        "a:0",
        "-show_entries",
        "stream=codec_name,sample_rate,channels,bit_rate,duration:format=duration,bit_rate",
        "-of",
        "json",
        str(path),
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        raise AudioIOError(f"ffprobe falhou ao ler {path.name}: {proc.stderr.strip()}")
    data = json.loads(proc.stdout or "{}")
    streams = data.get("streams") or []
    if not streams:
        raise AudioIOError(f"Nenhuma faixa de áudio encontrada em {path.name}")
    s = streams[0]
    fmt = data.get("format") or {}
    duration = float(s.get("duration") or fmt.get("duration") or 0.0)
    sample_rate = int(s.get("sample_rate") or 44100)
    channels = int(s.get("channels") or 2)
    codec = str(s.get("codec_name") or "unknown")
    bit_rate = int(s.get("bit_rate") or fmt.get("bit_rate") or 0)
    return AudioMetadata(
        duration_sec=duration,
        sample_rate=sample_rate,
        channels=channels,
        codec_name=codec,
        bit_rate=bit_rate,
    )


def convert_to_wav(
    input_path: Path,
    output_path: Path,
    sample_rate: int = 44100,
    channels: int = 2,
    subtype: str = "PCM_24",
) -> Path:
    """Decode any audio format supported by FFmpeg into uncompressed WAV."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    codec_map = {
        "PCM_16": "pcm_s16le",
        "PCM_24": "pcm_s24le",
        "FLOAT": "pcm_f32le",
    }
    pcm_codec = codec_map.get(subtype, "pcm_s24le")
    cmd = [
        "ffmpeg",
        "-y",
        "-i",
        str(input_path),
        "-vn",
        "-ar",
        str(sample_rate),
        "-ac",
        str(channels),
        "-acodec",
        pcm_codec,
        str(output_path),
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        raise AudioIOError(f"FFmpeg falhou ao converter para WAV: {proc.stderr.strip()}")
    return output_path


def read_audio(path: Path) -> Tuple[np.ndarray, int]:
    """Read audio into float32 numpy array with shape (samples, channels)."""
    data, sr = sf.read(str(path), dtype="float32", always_2d=True)
    return data, int(sr)


def write_wav(path: Path, audio: np.ndarray, sample_rate: int, subtype: str = "PCM_24") -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    arr = np.asarray(audio, dtype=np.float32)
    if arr.ndim == 1:
        arr = arr[:, np.newaxis]
    sf.write(str(path), arr, sample_rate, subtype=subtype)
    return path


def export_mp3_320(input_wav: Path, output_mp3: Path, bitrate: str = "320k") -> Path:
    """Encode uncompressed WAV to maximum-quality CBR 320 kbps MP3 using LAME."""
    output_mp3.parent.mkdir(parents=True, exist_ok=True)
    cmd = [
        "ffmpeg",
        "-y",
        "-i",
        str(input_wav),
        "-vn",
        "-codec:a",
        "libmp3lame",
        "-b:a",
        bitrate,
        "-compression_level",
        "0",
        "-joint_stereo",
        "0",
        "-map_metadata",
        "-1",
        str(output_mp3),
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        raise AudioIOError(f"FFmpeg falhou ao exportar MP3: {proc.stderr.strip()}")
    return output_mp3


def export_wav(input_wav: Path, output_wav: Path, bit_depth: int = 24, sample_rate: int = 44100) -> Path:
    subtype = "PCM_24" if bit_depth == 24 else "PCM_16"
    return convert_to_wav(input_wav, output_wav, sample_rate=sample_rate, channels=2, subtype=subtype)
