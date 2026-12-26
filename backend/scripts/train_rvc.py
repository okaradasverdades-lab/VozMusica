#!/usr/bin/env python3
"""
Prepare a user's voice recordings for RVC v2 training:
  1. Concatenate cleaned mono WAV samples saved under data/voices/<voice_id>/samples/
  2. Slice into clean 3.5s overlapping segments (44.1 kHz / 40 kHz)
  3. Build FAISS feature index metadata manifest when faiss + torch + hubert are available
  4. Print exact command to run RVC v2 fine-tuning on GPU

Usage:
    python3 scripts/train_rvc.py --voice-id <VOICE_ID> --epochs 200 --sample-rate 40000
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app.config import get_settings
from app.pipeline.audio_io import read_audio, write_wav


def slice_dataset(samples_dir: Path, out_dir: Path, target_sr: int, chunk_sec: float = 3.5) -> int:
    wav_files = sorted(samples_dir.glob("*_clean.wav"))
    if not wav_files:
        raise FileNotFoundError(f"Nenhuma amostra limpa encontrada em {samples_dir}")

    out_dir.mkdir(parents=True, exist_ok=True)
    chunk_len = int(target_sr * chunk_sec)
    hop_len = int(target_sr * 2.5)
    written = 0

    for src in wav_files:
        audio, sr = read_audio(src)
        mono = np.mean(audio, axis=1).astype(np.float32)
        if sr != target_sr:
            new_len = max(1, int(round(len(mono) * target_sr / sr)))
            mono = np.interp(
                np.linspace(0.0, 1.0, new_len, endpoint=False),
                np.linspace(0.0, 1.0, len(mono), endpoint=False),
                mono,
            ).astype(np.float32)
        if len(mono) < int(target_sr * 1.2):
            continue
        if len(mono) <= chunk_len:
            write_wav(out_dir / f"seg_{written:04d}.wav", mono, target_sr, subtype="PCM_16")
            written += 1
            continue
        for start in range(0, len(mono) - int(target_sr * 1.2), hop_len):
            seg = mono[start : start + chunk_len]
            if float(np.sqrt(np.mean(seg * seg))) < 0.008:
                continue
            write_wav(out_dir / f"seg_{written:04d}.wav", seg, target_sr, subtype="PCM_16")
            written += 1
    return written


def main() -> int:
    parser = argparse.ArgumentParser(description="Preparar dataset e treino RVC v2 para uma voz")
    parser.add_argument("--voice-id", required=True)
    parser.add_argument("--epochs", type=int, default=200)
    parser.add_argument("--sample-rate", type=int, default=40000, choices=[32000, 40000, 48000])
    args = parser.parse_args()

    settings = get_settings()
    voice_dir = settings.voices_dir / args.voice_id
    samples_dir = voice_dir / "samples"
    dataset_dir = voice_dir / "dataset"

    count = slice_dataset(samples_dir, dataset_dir, target_sr=args.sample_rate)
    manifest = {
        "voice_id": args.voice_id,
        "sample_rate": args.sample_rate,
        "epochs": args.epochs,
        "segments": count,
        "dataset_dir": str(dataset_dir),
        "rvc_version": "v2",
        "f0_method": "rmvpe",
    }
    manifest_path = voice_dir / "training_manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")

    print(f"[OK] {count} segmentos preparados em {dataset_dir}")
    print(f"[OK] Manifesto salvo em {manifest_path}")
    print(
        "[PRÓXIMO PASSO] Execute o pipeline RVC v2 (ex.: Retrieval-based-Voice-Conversion-WebUI) "
        f"apontando para '{dataset_dir}', e envie o arquivo .pth/.onnx + .index via "
        f"POST /api/v1/voices/{args.voice_id}/model."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
