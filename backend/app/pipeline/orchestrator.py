from __future__ import annotations

import logging
import threading
from pathlib import Path
from typing import Set

from app.config import Settings
from app.pipeline.audio_io import convert_to_wav, export_mp3_320, export_wav, probe_audio
from app.pipeline.converter import ConversionModelUnavailableError, VoiceConverter
from app.pipeline.pitch_extractor import extract_f0
from app.pipeline.recombiner import recombine_stems
from app.pipeline.separator import DemucsSeparator, SeparatorUnavailableError
from app.schemas import ConversionJob, ExportFormat, JobStatus
from app.storage import LocalStore

logger = logging.getLogger("vozmusica.orchestrator")


class PipelineOrchestrator:
    """Runs real end-to-end audio conversion jobs in background threads with cancellation."""

    def __init__(self, settings: Settings, store: LocalStore) -> None:
        self.settings = settings
        self.store = store
        self._cancelled: Set[str] = set()
        self._lock = threading.Lock()

    def cancel(self, job_id: str) -> None:
        with self._lock:
            self._cancelled.add(job_id)

    def _is_cancelled(self, job_id: str) -> bool:
        with self._lock:
            return job_id in self._cancelled

    def start_job(self, job_id: str, input_file: Path) -> None:
        thread = threading.Thread(
            target=self._run_safe,
            args=(job_id, input_file),
            daemon=True,
            name=f"job-{job_id[:8]}",
        )
        thread.start()

    def _update(
        self,
        job: ConversionJob,
        status: JobStatus,
        progress: float,
        message: str,
    ) -> None:
        job.status = status
        job.progress = round(min(max(progress, 0.0), 1.0), 3)
        job.stage_message = message
        self.store.save_job(job)

    def _run_safe(self, job_id: str, input_file: Path) -> None:
        job = self.store.get_job(job_id)
        if not job:
            return
        try:
            self._run(job, input_file)
        except (SeparatorUnavailableError, ConversionModelUnavailableError) as exc:
            logger.warning("Job %s blocked by missing engine/model: %s", job_id, exc)
            job.error_code = "ENGINE_NOT_READY"
            job.error_message = str(exc)
            self._update(job, JobStatus.FAILED, job.progress, str(exc))
        except Exception as exc:  # noqa: BLE001
            logger.exception("Job %s failed", job_id)
            job.error_code = "PIPELINE_ERROR"
            job.error_message = str(exc)
            self._update(job, JobStatus.FAILED, job.progress, f"Erro no processamento: {exc}")
        finally:
            with self._lock:
                self._cancelled.discard(job_id)

    def _run(self, job: ConversionJob, input_file: Path) -> None:
        job_dir = self.settings.jobs_dir / job.job_id
        job_dir.mkdir(parents=True, exist_ok=True)

        # 1. Validate & decode original song
        self._update(job, JobStatus.VALIDATING, 0.05, "Analisando música original...")
        meta = probe_audio(input_file)
        job.duration_sec = round(meta.duration_sec, 3)
        job.sample_rate = self.settings.sample_rate

        original_wav = job_dir / "original.wav"
        convert_to_wav(
            input_file,
            original_wav,
            sample_rate=self.settings.sample_rate,
            channels=2,
            subtype="PCM_24",
        )
        job.artifacts.original_wav = str(original_wav)
        self.store.save_job(job)

        if self._is_cancelled(job.job_id):
            self._update(job, JobStatus.CANCELLED, job.progress, "Cancelado pelo usuário.")
            return

        # 2. Separate vocals and instrumental (Demucs neural separation)
        self._update(
            job,
            JobStatus.SEPARATING,
            0.20,
            f"Separando vocal e instrumental ({job.options.separator_model})...",
        )
        separator = DemucsSeparator(device=self.settings.device)
        stems = separator.separate(
            original_wav,
            job_dir,
            model_name=job.options.separator_model,
            sample_rate=self.settings.sample_rate,
        )
        job.artifacts.vocals_original_wav = str(stems.vocals_wav)
        job.artifacts.instrumental_wav = str(stems.instrumental_wav)
        self.store.save_job(job)

        if self._is_cancelled(job.job_id):
            self._update(job, JobStatus.CANCELLED, job.progress, "Cancelado pelo usuário.")
            return

        # 3. Extract F0 pitch contour preserving melody, vibrato, notes, breath
        self._update(
            job,
            JobStatus.EXTRACTING_PITCH,
            0.45,
            f"Extraindo melodia e afinação (F0 / {job.options.f0_method})...",
        )
        contour = extract_f0(
            stems.vocals_wav,
            method=job.options.f0_method,
            rmvpe_dir=self.settings.rmvpe_dir,
            median_filter_radius=job.options.filter_radius,
        )
        f0_path = job_dir / "f0_contour.json"
        contour.save_json(f0_path)
        job.artifacts.f0_contour_json = str(f0_path)
        job.metrics["source_median_f0_hz"] = round(contour.median_f0_hz, 2)
        self.store.save_job(job)

        if self._is_cancelled(job.job_id):
            self._update(job, JobStatus.CANCELLED, job.progress, "Cancelado pelo usuário.")
            return

        # 4. Run real AI Voice Conversion (RVC v2 / ONNX)
        voice = self.store.get_voice(job.voice_id)
        if not voice:
            raise ValueError(f"Perfil de voz não encontrado: {job.voice_id}")

        self._update(
            job,
            JobStatus.CONVERTING_VOICE,
            0.65,
            f"Convertendo vocal para a voz '{voice.name}'...",
        )
        converter = VoiceConverter(
            hubert_dir=self.settings.hubert_dir,
            rmvpe_dir=self.settings.rmvpe_dir,
            device=self.settings.device,
        )
        vocals_converted_wav = job_dir / "vocals_converted.wav"
        conv_result = converter.convert(
            vocal_wav=stems.vocals_wav,
            output_wav=vocals_converted_wav,
            voice=voice,
            pitch_contour=contour,
            options=job.options,
        )
        job.artifacts.vocals_converted_wav = str(conv_result.converted_vocal_wav)
        job.engine_used = f"{stems.engine} + {contour.method} + {conv_result.engine_used}"
        self.store.save_job(job)

        if self._is_cancelled(job.job_id):
            self._update(job, JobStatus.CANCELLED, job.progress, "Cancelado pelo usuário.")
            return

        # 5. Sample-accurate stem recombination preserving 100% of original instrumental
        self._update(
            job,
            JobStatus.RECOMBINING,
            0.82,
            "Recombinando voz convertida com instrumental original...",
        )
        mixed_wav_24 = job_dir / "final_master_24bit.wav"
        rec_result = recombine_stems(
            instrumental_wav=stems.instrumental_wav,
            vocals_original_wav=stems.vocals_wav,
            vocals_converted_wav=conv_result.converted_vocal_wav,
            output_wav=mixed_wav_24,
            rms_mix_rate=job.options.rms_mix_rate,
            vocal_gain_db=job.options.vocal_gain_db,
            preserve_reverb=job.options.preserve_reverb,
        )
        job.artifacts.mixed_wav_24 = str(rec_result.mixed_wav_24)
        job.metrics.update(rec_result.metrics)
        self.store.save_job(job)

        # 6. Export MP3 320 kbps CBR and/or WAV 16-bit/24-bit
        self._update(
            job,
            JobStatus.EXPORTING,
            0.93,
            "Exportando arquivos finais (MP3 320 kbps / WAV 24-bit)...",
        )
        if ExportFormat.MP3_320 in job.options.export_formats:
            mp3_out = job_dir / "final_master_320kbps.mp3"
            export_mp3_320(mixed_wav_24, mp3_out, bitrate=self.settings.mp3_bitrate)
            job.artifacts.mixed_mp3_320 = str(mp3_out)

        if ExportFormat.WAV_16 in job.options.export_formats:
            wav16_out = job_dir / "final_master_16bit.wav"
            export_wav(mixed_wav_24, wav16_out, bit_depth=16, sample_rate=self.settings.sample_rate)
            job.artifacts.mixed_wav_16 = str(wav16_out)

        self._update(job, JobStatus.COMPLETED, 1.0, "Conversão concluída com sucesso!")
