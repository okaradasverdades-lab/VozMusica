from __future__ import annotations

import importlib.util
import shutil
from typing import List, Optional

from app import __version__
from app.config import Settings
from app.schemas import EngineCapabilities


def _has_module(name: str) -> bool:
    return importlib.util.find_spec(name) is not None


def detect_capabilities(settings: Settings) -> EngineCapabilities:
    ffmpeg_ok = shutil.which("ffmpeg") is not None and shutil.which("ffprobe") is not None

    gpu_available = False
    gpu_name: Optional[str] = None
    if _has_module("torch"):
        import torch  # type: ignore

        if torch.cuda.is_available():
            gpu_available = True
            gpu_name = torch.cuda.get_device_name(0)
        elif hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
            gpu_available = True
            gpu_name = "Apple MPS"

    if settings.device == "cuda" and gpu_available:
        device = "cuda"
    elif settings.device == "cpu":
        device = "cpu"
    else:
        device = "cuda" if gpu_available else "cpu"

    separator_engines: List[str] = []
    if _has_module("demucs") and _has_module("torch"):
        separator_engines.extend(["htdemucs_ft", "htdemucs", "mdx_extra_q"])

    f0_engines: List[str] = []
    rmvpe_weights = list(settings.rmvpe_dir.glob("*.pt")) + list(settings.rmvpe_dir.glob("*.onnx"))
    rmvpe_ready = bool(rmvpe_weights) and (_has_module("torch") or _has_module("onnxruntime"))
    if rmvpe_ready:
        f0_engines.append("rmvpe")
    if _has_module("torchcrepe") and _has_module("torch"):
        f0_engines.append("crepe")
    if _has_module("parselmouth"):
        f0_engines.append("harvest_praat")
    if _has_module("librosa"):
        f0_engines.append("pyin")
    # Built-in DSP autocorrelation/YIN extractor (always available with numpy/scipy)
    if _has_module("numpy") and _has_module("scipy"):
        f0_engines.append("yin_dsp")

    hubert_weights = (
        list(settings.hubert_dir.glob("*.pt"))
        + list(settings.hubert_dir.glob("*.onnx"))
        + list(settings.hubert_dir.glob("*.safetensors"))
    )
    hubert_ready = bool(hubert_weights) and (_has_module("torch") or _has_module("onnxruntime"))
    faiss_available = _has_module("faiss")

    conversion_engines: List[str] = []
    rvc_models = list(settings.rvc_models_dir.glob("*.pth")) + list(
        settings.rvc_models_dir.glob("*.onnx")
    )
    rvc_ready = hubert_ready and (rmvpe_ready or "crepe" in f0_engines or "pyin" in f0_engines)
    if rvc_ready and (_has_module("torch") or _has_module("onnxruntime")):
        conversion_engines.append("rvc_v2")
    if _has_module("onnxruntime") and rvc_models:
        conversion_engines.append("rvc_onnx")

    missing: List[str] = []
    if not ffmpeg_ok:
        missing.append("ffmpeg / ffprobe")
    if not separator_engines:
        missing.append("demucs + torch (separação neural de vocal/instrumental)")
    if not hubert_ready:
        missing.append(f"pesos HuBERT/ContentVec em {settings.hubert_dir}")
    if not rmvpe_ready:
        missing.append(f"pesos RMVPE em {settings.rmvpe_dir}")
    if not faiss_available:
        missing.append("faiss-cpu (recuperação de timbre vocal sem artefatos)")

    return EngineCapabilities(
        api_version=__version__,
        device=device,
        gpu_available=gpu_available,
        gpu_name=gpu_name,
        ffmpeg_available=ffmpeg_ok,
        separator_available=bool(separator_engines),
        separator_engines=separator_engines,
        f0_engines=f0_engines,
        conversion_engines=conversion_engines,
        hubert_ready=hubert_ready,
        rmvpe_ready=rmvpe_ready,
        faiss_available=faiss_available,
        rvc_ready=rvc_ready,
        missing_components=missing,
        ready_for_full_conversion=bool(ffmpeg_ok and separator_engines and conversion_engines),
    )
