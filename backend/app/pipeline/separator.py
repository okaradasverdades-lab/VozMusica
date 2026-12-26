from __future__ import annotations

import importlib.util
import shutil
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

from app.pipeline.audio_io import read_audio, write_wav


class SeparatorUnavailableError(RuntimeError):
    """Raised when no neural source separation engine (Demucs) is installed."""


@dataclass(frozen=True)
class SeparatedStems:
    vocals_wav: Path
    instrumental_wav: Path
    engine: str


class DemucsSeparator:
    """
    Real neural music source separation powered by Meta Demucs (htdemucs_ft / htdemucs / mdx_extra_q).
    Splits input track into 2 phase-coherent stems: `vocals` and `no_vocals` (instrumental).
    """

    SUPPORTED_MODELS = {"htdemucs_ft", "htdemucs", "mdx_extra_q", "mdx_extra"}

    def __init__(self, device: str = "auto") -> None:
        self.device = device

    @staticmethod
    def is_available() -> bool:
        return (
            importlib.util.find_spec("demucs") is not None
            and importlib.util.find_spec("torch") is not None
        )

    def separate(
        self,
        input_wav: Path,
        output_dir: Path,
        model_name: str = "htdemucs_ft",
        sample_rate: int = 44100,
    ) -> SeparatedStems:
        if not self.is_available():
            raise SeparatorUnavailableError(
                "Demucs não está instalado neste servidor. Instale requirements.txt "
                "(torch, torchaudio, demucs) para separação vocal/instrumental de alta precisão."
            )

        selected_model = model_name if model_name in self.SUPPORTED_MODELS else "htdemucs_ft"
        demucs_out = output_dir / "demucs_raw"
        demucs_out.mkdir(parents=True, exist_ok=True)

        resolved_device = self.device
        if resolved_device == "auto":
            import torch  # type: ignore

            resolved_device = "cuda" if torch.cuda.is_available() else "cpu"

        cmd = [
            sys.executable,
            "-m",
            "demucs",
            "--two-stems=vocals",
            "-n",
            selected_model,
            "--device",
            resolved_device,
            "--float32",
            "-o",
            str(demucs_out),
            str(input_wav),
        ]

        proc = subprocess.run(cmd, capture_output=True, text=True, check=False)
        if proc.returncode != 0:
            raise RuntimeError(
                f"Demucs falhou ({selected_model}): {proc.stderr.strip()[-600:]}"
            )

        stem_dir = demucs_out / selected_model / input_wav.stem
        vocals_src = stem_dir / "vocals.wav"
        inst_src = stem_dir / "no_vocals.wav"
        if not vocals_src.exists() or not inst_src.exists():
            raise RuntimeError(f"Saídas do Demucs não encontradas em {stem_dir}")

        vocals_dst = output_dir / "vocals_original.wav"
        inst_dst = output_dir / "instrumental.wav"

        # Guarantee identical length & sample rate with original track
        orig_audio, orig_sr = read_audio(input_wav)
        voc_audio, voc_sr = read_audio(vocals_src)
        inst_audio, inst_sr = read_audio(inst_src)

        if voc_sr == orig_sr and inst_sr == orig_sr:
            target_len = orig_audio.shape[0]
            voc_aligned = _pad_or_trim(voc_audio, target_len)
            inst_aligned = _pad_or_trim(inst_audio, target_len)
            write_wav(vocals_dst, voc_aligned, orig_sr, subtype="PCM_24")
            write_wav(inst_dst, inst_aligned, orig_sr, subtype="PCM_24")
        else:
            shutil.copy2(vocals_src, vocals_dst)
            shutil.copy2(inst_src, inst_dst)

        return SeparatedStems(
            vocals_wav=vocals_dst,
            instrumental_wav=inst_dst,
            engine=f"demucs:{selected_model}:{resolved_device}",
        )


def _pad_or_trim(audio, target_len: int):
    import numpy as np

    cur = audio.shape[0]
    if cur == target_len:
        return audio
    if cur > target_len:
        return audio[:target_len]
    pad = np.zeros((target_len - cur, audio.shape[1]), dtype=audio.dtype)
    return np.concatenate([audio, pad], axis=0)
