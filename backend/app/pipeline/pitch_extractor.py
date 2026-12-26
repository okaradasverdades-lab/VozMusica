from __future__ import annotations

import importlib.util
import json
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

import numpy as np
from scipy.signal import medfilt

from app.pipeline.audio_io import read_audio


@dataclass(frozen=True)
class PitchContour:
    times_sec: np.ndarray
    f0_hz: np.ndarray
    voiced: np.ndarray
    method: str
    hop_length: int
    sample_rate: int
    median_f0_hz: float

    def save_json(self, output_path: Path) -> Path:
        output_path.parent.mkdir(parents=True, exist_ok=True)
        payload = {
            "method": self.method,
            "sample_rate": self.sample_rate,
            "hop_length": self.hop_length,
            "median_f0_hz": round(self.median_f0_hz, 2),
            "voiced_ratio": round(float(np.mean(self.voiced)), 4) if len(self.voiced) else 0.0,
            "times_sec": [round(float(t), 4) for t in self.times_sec],
            "f0_hz": [round(float(f), 2) for f in self.f0_hz],
            "voiced": [bool(v) for v in self.voiced],
        }
        output_path.write_text(json.dumps(payload), encoding="utf-8")
        return output_path


def extract_f0(
    vocal_wav: Path,
    method: str = "rmvpe",
    rmvpe_dir: Optional[Path] = None,
    fmin: float = 55.0,
    fmax: float = 1100.0,
    hop_ms: float = 10.0,
    median_filter_radius: int = 3,
) -> PitchContour:
    """
    Extract high-resolution F0 (fundamental frequency / melody / vibrato) contour
    from the isolated vocal stem.

    Priority chain:
      1. RMVPE (best singing robustness, requires weights in models/rmvpe)
      2. TorchCrepe (neural pitch tracker)
      3. Praat Harvest (parselmouth)
      4. librosa pYIN
      5. Built-in YIN (CMNDF) DSP extractor in pure NumPy/SciPy (always available)
    """
    audio, sr = read_audio(vocal_wav)
    mono = np.mean(audio, axis=1).astype(np.float32)
    hop_length = max(1, int(sr * hop_ms / 1000.0))

    if method == "rmvpe" and rmvpe_dir and _rmvpe_ready(rmvpe_dir):
        contour = _extract_rmvpe(mono, sr, hop_length, rmvpe_dir, fmin, fmax)
    elif method in ("rmvpe", "crepe") and _has_module("torchcrepe") and _has_module("torch"):
        contour = _extract_crepe(mono, sr, hop_length, fmin, fmax)
    elif method in ("rmvpe", "harvest", "harvest_praat") and _has_module("parselmouth"):
        contour = _extract_praat(mono, sr, hop_ms, fmin, fmax)
    elif _has_module("librosa"):
        contour = _extract_librosa_pyin(mono, sr, hop_length, fmin, fmax)
    else:
        contour = _extract_yin_dsp(mono, sr, hop_length, fmin, fmax)

    f0 = contour.f0_hz.copy()
    if median_filter_radius >= 3:
        k = median_filter_radius if median_filter_radius % 2 == 1 else median_filter_radius + 1
        voiced_idx = np.where(f0 > 0)[0]
        if voiced_idx.size > k:
            smoothed = medfilt(f0, kernel_size=min(k, 7))
            # Preserve exact unvoiced frames (breath, consonants)
            f0 = np.where(contour.voiced, smoothed, 0.0)

    voiced_vals = f0[f0 > 0]
    median_hz = float(np.median(voiced_vals)) if voiced_vals.size > 0 else 0.0

    return PitchContour(
        times_sec=contour.times_sec,
        f0_hz=f0,
        voiced=f0 > 0,
        method=contour.method,
        hop_length=contour.hop_length,
        sample_rate=sr,
        median_f0_hz=median_hz,
    )


def _has_module(name: str) -> bool:
    return importlib.util.find_spec(name) is not None


def _rmvpe_ready(rmvpe_dir: Path) -> bool:
    return bool(list(rmvpe_dir.glob("*.pt")) + list(rmvpe_dir.glob("*.onnx"))) and _has_module(
        "torch"
    )


def _extract_rmvpe(
    mono: np.ndarray, sr: int, hop_length: int, rmvpe_dir: Path, fmin: float, fmax: float
) -> PitchContour:
    """Adapter for official RMVPE weights (.pt). Falls back cleanly if model loader unavailable."""
    model_files = sorted(rmvpe_dir.glob("*.pt"))
    if model_files and _has_module("rmvpe"):
        from rmvpe import RMVPE  # type: ignore
        import torch  # type: ignore
        import torchaudio  # type: ignore

        device = "cuda" if torch.cuda.is_available() else "cpu"
        wav_16k = torchaudio.functional.resample(torch.from_numpy(mono), sr, 16000).numpy()
        extractor = RMVPE(str(model_files[0]), is_half=(device == "cuda"), device=device)
        f0 = extractor.infer_from_audio(wav_16k, thred=0.03).astype(np.float32)
        f0 = np.where((f0 >= fmin) & (f0 <= fmax), f0, 0.0)
        times = np.arange(len(f0), dtype=np.float32) * 0.01
        return PitchContour(times, f0, f0 > 0, "rmvpe", 160, 16000, float(np.median(f0[f0 > 0])) if np.any(f0 > 0) else 0.0)
    if _has_module("torchcrepe"):
        return _extract_crepe(mono, sr, hop_length, fmin, fmax)
    if _has_module("parselmouth"):
        return _extract_praat(mono, sr, hop_length * 1000.0 / sr, fmin, fmax)
    if _has_module("librosa"):
        return _extract_librosa_pyin(mono, sr, hop_length, fmin, fmax)
    return _extract_yin_dsp(mono, sr, hop_length, fmin, fmax)


def _extract_crepe(
    mono: np.ndarray, sr: int, hop_length: int, fmin: float, fmax: float
) -> PitchContour:
    import torch  # type: ignore
    import torchcrepe  # type: ignore

    device = "cuda" if torch.cuda.is_available() else "cpu"
    audio_t = torch.from_numpy(mono).unsqueeze(0).to(device)
    f0, periodicity = torchcrepe.predict(
        audio_t,
        sr,
        hop_length=hop_length,
        fmin=fmin,
        fmax=fmax,
        model="full",
        decoder=torchcrepe.decode.weighted_argmax,
        return_periodicity=True,
        device=device,
    )
    f0_np = f0.squeeze(0).cpu().numpy().astype(np.float32)
    pd_np = periodicity.squeeze(0).cpu().numpy().astype(np.float32)
    voiced = pd_np >= 0.45
    f0_np = np.where(voiced, f0_np, 0.0)
    times = np.arange(len(f0_np), dtype=np.float32) * (hop_length / float(sr))
    return PitchContour(times, f0_np, voiced, "crepe", hop_length, sr, 0.0)


def _extract_praat(
    mono: np.ndarray, sr: int, hop_ms: float, fmin: float, fmax: float
) -> PitchContour:
    import parselmouth  # type: ignore

    sound = parselmouth.Sound(mono.astype(np.float64), sampling_frequency=sr)
    pitch = sound.to_pitch_ac(
        time_step=hop_ms / 1000.0,
        pitch_floor=fmin,
        pitch_ceiling=fmax,
    )
    f0 = pitch.selected_array["frequency"].astype(np.float32)
    times = pitch.xs().astype(np.float32)
    voiced = (f0 >= fmin) & (f0 <= fmax)
    f0 = np.where(voiced, f0, 0.0)
    return PitchContour(times, f0, voiced, "harvest_praat", int(sr * hop_ms / 1000.0), sr, 0.0)


def _extract_librosa_pyin(
    mono: np.ndarray, sr: int, hop_length: int, fmin: float, fmax: float
) -> PitchContour:
    import librosa  # type: ignore

    f0, voiced_flag, _ = librosa.pyin(
        mono, fmin=fmin, fmax=fmax, sr=sr, hop_length=hop_length
    )
    f0 = np.nan_to_num(f0, nan=0.0).astype(np.float32)
    voiced = np.asarray(voiced_flag, dtype=bool) & (f0 > 0)
    times = np.arange(len(f0), dtype=np.float32) * (hop_length / float(sr))
    return PitchContour(times, f0, voiced, "pyin", hop_length, sr, 0.0)


def _extract_yin_dsp(
    mono: np.ndarray,
    sr: int,
    hop_length: int,
    fmin: float = 55.0,
    fmax: float = 1100.0,
    threshold: float = 0.15,
) -> PitchContour:
    """
    Real YIN (de Cheveigné & Kawahara, 2002) F0 estimator using FFT autocorrelation
    and parabolic interpolation. Accurate on singing voice without external ML deps.
    """
    # Downsample internally if very high SR for speed & stability
    target_sr = sr
    work = mono
    if sr > 24000:
        step = max(1, sr // 16000)
        work = mono[::step]
        target_sr = sr / step
        eff_hop = max(1, int(round(hop_length / step)))
    else:
        eff_hop = hop_length

    tau_min = max(2, int(target_sr / fmax))
    tau_max = int(target_sr / fmin)
    win_len = max(tau_max * 2, 1024)
    fft_size = 1 << int(np.ceil(np.log2(win_len * 2)))

    n_frames = max(0, (len(work) - win_len) // eff_hop + 1)
    f0 = np.zeros(n_frames, dtype=np.float32)
    voiced = np.zeros(n_frames, dtype=bool)
    rms_gate = 0.01

    for i in range(n_frames):
        start = i * eff_hop
        frame = work[start : start + win_len]
        if float(np.sqrt(np.mean(frame * frame))) < rms_gate:
            continue

        # Squared difference function via FFT
        f_fft = np.fft.rfft(frame, n=fft_size)
        acf = np.fft.irfft(f_fft * np.conj(f_fft), n=fft_size)[: tau_max + 1]
        energy = np.sum(frame * frame)
        # Approximate cumulative energy terms for fast YIN d(tau)
        sq = frame * frame
        cs = np.concatenate([[0.0], np.cumsum(sq)])
        e0 = cs[win_len - np.arange(tau_max + 1)]
        e1 = cs[win_len] - cs[np.arange(tau_max + 1)]
        diff = np.maximum(0.0, e0 + e1 - 2.0 * acf)

        cmndf = np.ones_like(diff)
        running_sum = np.cumsum(diff[1:])
        denom = np.where(running_sum > 1e-12, running_sum, 1e-12)
        cmndf[1:] = diff[1:] * np.arange(1, tau_max + 1) / denom

        # Absolute threshold search
        candidates = np.where(cmndf[tau_min:tau_max] < threshold)[0]
        if candidates.size == 0:
            continue
        tau = int(candidates[0]) + tau_min
        while tau + 1 < tau_max and cmndf[tau + 1] < cmndf[tau]:
            tau += 1

        # Parabolic interpolation around tau minimum
        if 1 <= tau < tau_max:
            s0, s1, s2 = cmndf[tau - 1], cmndf[tau], cmndf[tau + 1]
            denom_p = s0 - 2.0 * s1 + s2
            delta = 0.5 * (s0 - s2) / denom_p if abs(denom_p) > 1e-12 else 0.0
            better_tau = tau + np.clip(delta, -0.5, 0.5)
        else:
            better_tau = float(tau)

        freq = float(target_sr / better_tau)
        if fmin <= freq <= fmax:
            f0[i] = freq
            voiced[i] = True

    times = np.arange(n_frames, dtype=np.float32) * (hop_length / float(sr))
    return PitchContour(times, f0, voiced, "yin_dsp", hop_length, sr, 0.0)


def recommend_pitch_shift_semitones(source_median_hz: float, target_median_hz: float) -> int:
    """Compute octave-aware semitone shift suggestion between original singer and user voice."""
    if source_median_hz <= 0 or target_median_hz <= 0:
        return 0
    raw = 12.0 * np.log2(target_median_hz / source_median_hz)
    # Snap toward closest octave difference (-12, 0, +12) for musical consistency
    if raw > 7.0:
        return 12
    if raw < -7.0:
        return -12
    return 0
