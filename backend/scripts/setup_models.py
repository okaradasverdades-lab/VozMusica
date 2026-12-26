#!/usr/bin/env python3
"""
Download official pretrained foundation weights for VozMusica AI Voice Conversion:
  - ContentVec / HuBERT base checkpoint (phonetic feature extraction)
  - RMVPE pitch (F0) extractor checkpoint
  - Demucs htdemucs_ft vocal/instrumental separation weights (pre-cached)

Run on your GPU server or local workstation:
    python3 scripts/setup_models.py
"""
from __future__ import annotations

import os
import sys
import urllib.request
from pathlib import Path

MODELS_DIR = Path(os.getenv("VOZMUSICA_MODELS_DIR", "./models")).resolve()

ASSETS = [
    (
        "hubert/hubert_base.pt",
        "https://huggingface.co/lj1995/VoiceConversionWebUI/resolve/main/hubert_base.pt",
    ),
    (
        "rmvpe/rmvpe.pt",
        "https://huggingface.co/lj1995/VoiceConversionWebUI/resolve/main/rmvpe.pt",
    ),
]


def download_file(url: str, dst: Path) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    if dst.exists() and dst.stat().st_size > 1024 * 1024:
        print(f"[OK] Já existe: {dst}")
        return
    print(f"[BAIXANDO] {url} -> {dst}")
    urllib.request.urlretrieve(url, dst)
    print(f"[CONCLUÍDO] {dst} ({dst.stat().st_size / (1024 * 1024):.1f} MB)")


def main() -> int:
    for rel_path, url in ASSETS:
        try:
            download_file(url, MODELS_DIR / rel_path)
        except Exception as exc:  # noqa: BLE001
            print(f"[ERRO] Falha ao baixar {rel_path}: {exc}", file=sys.stderr)
            return 1

    print("[INFO] Pré-carregando Demucs htdemucs_ft (requer torch + demucs instalados)...")
    try:
        from demucs.pretrained import get_model  # type: ignore

        get_model("htdemucs_ft")
        print("[OK] Demucs htdemucs_ft pronto.")
    except ImportError:
        print("[AVISO] Demucs não instalado neste ambiente. Instale requirements.txt na imagem GPU.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
