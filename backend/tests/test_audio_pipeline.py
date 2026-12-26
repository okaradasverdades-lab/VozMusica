from __future__ import annotations

from pathlib import Path

import numpy as np

from app.pipeline.audio_io import convert_to_wav, export_mp3_320, export_wav, probe_audio, read_audio, write_wav
from app.pipeline.pitch_extractor import extract_f0, recommend_pitch_shift_semitones
from app.pipeline.recombiner import recombine_stems
from app.pipeline.voice_profile import analyze_and_prepare_voice_sample


def _sine_wave(freq_hz: float, duration_sec: float, sr: int = 44100, amp: float = 0.5) -> np.ndarray:
    t = np.arange(int(sr * duration_sec), dtype=np.float32) / float(sr)
    return (amp * np.sin(2.0 * np.pi * freq_hz * t)).astype(np.float32)


def test_ffmpeg_wav_and_mp3_320_export(tmp_path: Path):
    sr = 44100
    stereo = np.stack([_sine_wave(440.0, 2.0, sr, 0.4), _sine_wave(554.37, 2.0, sr, 0.4)], axis=1)
    src_wav = tmp_path / "src.wav"
    write_wav(src_wav, stereo, sr, subtype="PCM_24")

    mp3_path = tmp_path / "out_320.mp3"
    export_mp3_320(src_wav, mp3_path, bitrate="320k")
    meta = probe_audio(mp3_path)
    assert meta.codec_name == "mp3"
    assert meta.sample_rate == sr
    assert meta.bit_rate >= 300_000
    assert abs(meta.duration_sec - 2.0) < 0.15

    wav16_path = tmp_path / "out_16.wav"
    export_wav(src_wav, wav16_path, bit_depth=16, sample_rate=sr)
    meta16 = probe_audio(wav16_path)
    assert meta16.sample_rate == sr
    assert meta16.channels == 2


def test_voice_sample_analysis_and_vad_trimming(tmp_path: Path):
    sr = 44100
    silence = np.zeros(int(sr * 1.0), dtype=np.float32)
    voice = _sine_wave(220.0, 3.0, sr, amp=0.35)
    raw = np.concatenate([silence, voice, silence])
    raw_path = tmp_path / "user_recording.wav"
    write_wav(raw_path, raw, sr, subtype="PCM_16")

    clean_path = tmp_path / "clean.wav"
    info, out = analyze_and_prepare_voice_sample(
        input_path=raw_path,
        clean_output_wav=clean_path,
        sample_id="s1",
        original_filename="user_recording.wav",
        target_sr=sr,
    )
    assert out.exists()
    assert info.quality_ok is True
    # Trimmed silence should reduce duration from 5.0s down close to 3.0s
    assert 2.8 <= info.duration_sec <= 3.7
    assert info.clipping_ratio == 0.0
    assert info.snr_db > 15.0


def test_f0_extraction_preserves_pitch_and_vibrato(tmp_path: Path):
    sr = 44100
    dur = 2.0
    t = np.arange(int(sr * dur), dtype=np.float32) / float(sr)
    # Singing A4 (440 Hz) with 5 Hz vibrato (±12 Hz)
    inst_freq = 440.0 + 12.0 * np.sin(2.0 * np.pi * 5.0 * t)
    phase = 2.0 * np.pi * np.cumsum(inst_freq) / float(sr)
    vocal = (0.5 * np.sin(phase)).astype(np.float32)
    vocal_wav = tmp_path / "vocal_a4.wav"
    write_wav(vocal_wav, vocal, sr, subtype="PCM_24")

    contour = extract_f0(vocal_wav, method="yin_dsp")
    assert contour.method == "yin_dsp"
    assert abs(contour.median_f0_hz - 440.0) < 6.0
    voiced_f0 = contour.f0_hz[contour.voiced]
    assert np.std(voiced_f0) > 4.0  # Vibrato preserved!

    assert recommend_pitch_shift_semitones(130.0, 260.0) == 12
    assert recommend_pitch_shift_semitones(260.0, 130.0) == -12
    assert recommend_pitch_shift_semitones(220.0, 240.0) == 0


def test_recombiner_preserves_instrumental_and_prevents_clipping(tmp_path: Path):
    sr = 44100
    dur = 2.0
    inst = np.stack([_sine_wave(110.0, dur, sr, 0.7), _sine_wave(164.81, dur, sr, 0.7)], axis=1)
    orig_voc = np.stack([_sine_wave(440.0, dur, sr, 0.6), _sine_wave(440.0, dur, sr, 0.6)], axis=1)
    # Converted vocal deliberately louder to test RMS matching and limiter headroom
    conv_voc = np.stack([_sine_wave(440.0, dur, sr, 0.9), _sine_wave(440.0, dur, sr, 0.9)], axis=1)

    inst_path = tmp_path / "inst.wav"
    orig_voc_path = tmp_path / "orig_voc.wav"
    conv_voc_path = tmp_path / "conv_voc.wav"
    out_path = tmp_path / "master.wav"

    write_wav(inst_path, inst, sr)
    write_wav(orig_voc_path, orig_voc, sr)
    write_wav(conv_voc_path, conv_voc, sr)

    res = recombine_stems(
        instrumental_wav=inst_path,
        vocals_original_wav=orig_voc_path,
        vocals_converted_wav=conv_voc_path,
        output_wav=out_path,
        rms_mix_rate=0.25,
        vocal_gain_db=0.0,
        preserve_reverb=False,
    )
    assert out_path.exists()
    assert res.metrics["peak_after_dbfs"] <= -0.99
    assert res.metrics["instrumental_preservation_corr"] > 0.9999

    master, m_sr = read_audio(out_path)
    assert m_sr == sr
    assert master.shape == inst.shape
    assert float(np.max(np.abs(master))) <= 0.90
