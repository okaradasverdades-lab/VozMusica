from __future__ import annotations

import importlib.util
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

import numpy as np

from app.pipeline.audio_io import read_audio, write_wav
from app.pipeline.pitch_extractor import PitchContour
from app.schemas import ConversionOptions, VoiceProfile


class ConversionModelUnavailableError(RuntimeError):
    """
    Raised when the required neural voice conversion weights/runtime (RVC v2 / HuBERT / ONNX)
    are not installed. VozMusica never simulates or fakes AI conversion output.
    """


@dataclass(frozen=True)
class ConversionResult:
    converted_vocal_wav: Path
    engine_used: str


class VoiceConverter:
    """
    Unified interface for neural singing voice conversion:
      - RVC v2 (ContentVec/HuBERT + NSF-HiFiGAN + FAISS timbre retrieval)
      - ONNX Runtime RVC export (compatible with CPU / GPU / mobile-exported models)
    """

    def __init__(self, hubert_dir: Path, rmvpe_dir: Path, device: str = "auto") -> None:
        self.hubert_dir = hubert_dir
        self.rmvpe_dir = rmvpe_dir
        self.device = device

    def convert(
        self,
        vocal_wav: Path,
        output_wav: Path,
        voice: VoiceProfile,
        pitch_contour: PitchContour,
        options: ConversionOptions,
    ) -> ConversionResult:
        model_path = Path(voice.model_path) if voice.model_path else None
        index_path = Path(voice.index_path) if voice.index_path else None

        if model_path is None or not model_path.exists():
            raise ConversionModelUnavailableError(
                f"O perfil de voz '{voice.name}' ainda não possui um modelo neural RVC (.pth/.onnx) "
                "treinado. Envie suas gravações e execute 'scripts/train_rvc.py' (ou importe o arquivo "
                ".pth/.onnx no servidor GPU)."
            )

        # 1) ONNX Runtime RVC execution (portable, low-overhead)
        if model_path.suffix.lower() == ".onnx":
            return self._convert_onnx(
                vocal_wav, output_wav, model_path, pitch_contour, options
            )

        # 2) PyTorch RVC v2 execution (ContentVec/HuBERT + FAISS + NSF-HiFiGAN)
        if model_path.suffix.lower() == ".pth":
            return self._convert_rvc_pytorch(
                vocal_wav, output_wav, model_path, index_path, pitch_contour, options
            )

        raise ConversionModelUnavailableError(
            f"Formato de modelo não suportado: {model_path.suffix}"
        )

    def _convert_rvc_pytorch(
        self,
        vocal_wav: Path,
        output_wav: Path,
        model_path: Path,
        index_path: Optional[Path],
        pitch_contour: PitchContour,
        options: ConversionOptions,
    ) -> ConversionResult:
        if importlib.util.find_spec("torch") is None:
            raise ConversionModelUnavailableError(
                "PyTorch não está instalado neste servidor. Instale requirements.txt."
            )

        hubert_candidates = list(self.hubert_dir.glob("*.pt")) + list(
            self.hubert_dir.glob("*.safetensors")
        )
        if not hubert_candidates:
            raise ConversionModelUnavailableError(
                f"Modelo base HuBERT/ContentVec ausente em {self.hubert_dir}. "
                "Execute 'python3 scripts/setup_models.py' para baixar os pesos oficiais."
            )

        # Support official rvc_python / fairseq inference stack when present in GPU image
        if importlib.util.find_spec("rvc_python") is not None:
            from rvc_python.infer import RVCInference  # type: ignore
            import torch  # type: ignore

            device = self.device
            if device == "auto":
                device = "cuda:0" if torch.cuda.is_available() else "cpu"

            rvc = RVCInference(device=device)
            rvc.load_model(str(model_path), index_path=str(index_path) if index_path else "")
            rvc.set_params(
                f0method=options.f0_method,
                f0up_key=options.pitch_shift,
                index_rate=options.index_rate,
                filter_radius=options.filter_radius,
                rms_mix_rate=options.rms_mix_rate,
                protect=options.protect_voiceless,
            )
            rvc.infer_file(str(vocal_wav), str(output_wav))
            return ConversionResult(
                converted_vocal_wav=output_wav,
                engine_used=f"rvc_v2:{device}:{options.f0_method}",
            )

        raise ConversionModelUnavailableError(
            "O runtime de inferência 'rvc_python' não está instalado. "
            "Use a imagem Docker GPU (backend/Dockerfile) ou forneça um modelo RVC exportado em .onnx."
        )

    def _convert_onnx(
        self,
        vocal_wav: Path,
        output_wav: Path,
        model_path: Path,
        pitch_contour: PitchContour,
        options: ConversionOptions,
    ) -> ConversionResult:
        if importlib.util.find_spec("onnxruntime") is None:
            raise ConversionModelUnavailableError(
                "onnxruntime não está instalado neste servidor."
            )
        hubert_onnx = sorted(self.hubert_dir.glob("*.onnx"))
        if not hubert_onnx:
            raise ConversionModelUnavailableError(
                f"ContentVec/HuBERT ONNX ausente em {self.hubert_dir}. "
                "Execute 'python3 scripts/setup_models.py'."
            )

        import onnxruntime as ort  # type: ignore

        providers = ["CUDAExecutionProvider", "CPUExecutionProvider"]
        hubert_sess = ort.InferenceSession(str(hubert_onnx[0]), providers=providers)
        rvc_sess = ort.InferenceSession(str(model_path), providers=providers)

        audio, sr = read_audio(vocal_wav)
        mono = np.mean(audio, axis=1).astype(np.float32)

        # Extract ContentVec phonetic representations at 16 kHz
        if sr != 16000:
            ratio = 16000.0 / float(sr)
            new_len = max(1, int(round(len(mono) * ratio)))
            x_old = np.linspace(0.0, 1.0, len(mono), endpoint=False)
            x_new = np.linspace(0.0, 1.0, new_len, endpoint=False)
            wav_16k = np.interp(x_new, x_old, mono).astype(np.float32)
        else:
            wav_16k = mono

        hubert_input_name = hubert_sess.get_inputs()[0].name
        feats = hubert_sess.run(None, {hubert_input_name: wav_16k[np.newaxis, :]})[0]

        n_frames = feats.shape[1]
        # Align F0 contour to feature frame count and apply semitone shift
        f0 = np.interp(
            np.linspace(0.0, 1.0, n_frames, endpoint=False),
            np.linspace(0.0, 1.0, max(1, len(pitch_contour.f0_hz)), endpoint=False),
            pitch_contour.f0_hz if len(pitch_contour.f0_hz) else np.zeros(1, dtype=np.float32),
        ).astype(np.float32)
        if options.pitch_shift != 0:
            factor = float(2.0 ** (options.pitch_shift / 12.0))
            f0 = np.where(f0 > 0, f0 * factor, 0.0)

        # Convert continuous F0 to coarse pitch bins (RVC standard 1..255)
        f0_mel = 1127.0 * np.log(1.0 + f0 / 700.0)
        f0_mel_min = 1127.0 * np.log(1.0 + 50.0 / 700.0)
        f0_mel_max = 1127.0 * np.log(1.0 + 1100.0 / 700.0)
        f0_coarse = np.where(
            f0 > 0,
            np.clip(np.rint((f0_mel - f0_mel_min) * 254.0 / (f0_mel_max - f0_mel_min) + 1.0), 1, 255),
            1,
        ).astype(np.int64)

        inputs = {
            "phone": feats.astype(np.float32),
            "phone_lengths": np.array([n_frames], dtype=np.int64),
            "pitch": f0_coarse[np.newaxis, :],
            "pitchf": f0[np.newaxis, :],
            "ds": np.array([0], dtype=np.int64),
            "rnd": np.random.randn(1, 192, n_frames).astype(np.float32) * 0.666,
        }
        # Keep only tensors required by the loaded ONNX graph
        expected = {inp.name for inp in rvc_sess.get_inputs()}
        filtered_inputs = {k: v for k, v in inputs.items() if k in expected}

        out_audio = rvc_sess.run(None, filtered_inputs)[0].squeeze().astype(np.float32)
        write_wav(output_wav, out_audio, sr, subtype="PCM_24")
        return ConversionResult(
            converted_vocal_wav=output_wav,
            engine_used="rvc_onnx",
        )
