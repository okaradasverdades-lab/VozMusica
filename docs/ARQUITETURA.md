# Arquitetura Técnica — VozMusica

## 1. Pipeline Real de Conversão de Voz Musical

```text
Música Original (MP3 / WAV / FLAC / M4A / OGG)
   │
   ▼  [FFmpeg: decode → WAV 44.1 kHz / 24-bit estéreo]
[1. Separação Neural — Demucs htdemucs_ft / htdemucs / mdx_extra_q]
   ├──► instrumental.wav  (INTOCADO: beat, melodia, instrumentos, efeitos)
   └──► vocals_original.wav
           │
           ├──► [2. Extração de Pitch F0 — RMVPE / CREPE / Praat / pYIN / YIN]
           │        (preserva notas, afinação, vibrato, respirações e pausas)
           │
           └──► [3. Conversão Vocal — RVC v2 (ContentVec + NSF-HiFiGAN + FAISS) ou ONNX]
                    └──► vocals_converted.wav (timbre natural do usuário)
                              │
                              ▼
[4. Recombinação de Precisão (recombiner.py)]
   - Alinhamento de taxa de amostragem, canais e comprimento exato por amostra
   - Casamento de loudness ativo (RMS) com o vocal original
   - Mistura de envelope dinâmico (rms_mix_rate) para manter respirações e fraseado
   - Ambiência sutil opcional aplicada APENAS ao vocal (instrumental 100% preservado)
   - Limitador transparente de pico real em -1.0 dBFS (sem distorção/clipping)
                              │
                              ▼
[5. Exportação Máxima (FFmpeg)]
   ├──► final_master_320kbps.mp3  (libmp3lame, CBR 320 kbps, compression_level 0)
   ├──► final_master_24bit.wav    (PCM 24-bit / 44.1 kHz)
   └──► final_master_16bit.wav    (PCM 16-bit / 44.1 kHz)
```

## 2. Compatibilidade Android 5.0 (API 21) → Android 16 (API 36)

| Recurso | API 21–28 (Android 5–9) | API 29–32 (Android 10–12) | API 33–36 (Android 13–16) |
|---|---|---|---|
| Interface | Jetpack Compose + Material 3 + Core Desugaring | Edge-to-edge + Material 3 | Edge-to-edge obrigatório (targetSdk 36) |
| Importação de áudio | `OpenDocument` (SAF) | `OpenDocument` (SAF) | `OpenDocument` (SAF) + `READ_MEDIA_AUDIO` |
| Exportação MP3/WAV | `DIRECTORY_MUSIC/VozMusica` + `MediaScanner` | `MediaStore.Audio.Media` (`RELATIVE_PATH`) | `MediaStore.Audio.Media` (`IS_PENDING`) |
| Reprodução A/B | Media3 ExoPlayer 1.4.1 | Media3 ExoPlayer 1.4.1 | Media3 ExoPlayer 1.4.1 |
| Gravação vocal | `AudioRecord` PCM 44.1 kHz 16-bit WAV | `AudioRecord` PCM 44.1 kHz 16-bit WAV | `AudioRecord` PCM 44.1 kHz 16-bit WAV |
| Processamento IA | Automático: Nuvem GPU | Híbrido (ONNX se >=6 GB RAM + arm64 + modelos) | Híbrido (ONNX se >=6 GB RAM + arm64 + modelos) |

## 3. Política de Honestidade Técnica (Zero Simulação)

- O endpoint `GET /api/v1/capabilities` informa exatamente quais motores e pesos reais estão instalados no servidor (`demucs`, `hubert`, `rmvpe`, `faiss`, `ffmpeg`, `cuda`).
- Caso um job seja enviado sem os pesos neurais necessários ou sem um modelo `.pth`/`.onnx` vinculado ao perfil vocal, o backend encerra a tarefa com erro explícito `ENGINE_NOT_READY` — **nunca** devolve áudio falso ou a voz original disfarçada.
- No Android, `LocalInferenceEngine` verifica a existência real de `hubert_base.onnx` e `rmvpe.onnx` em `filesDir/models/` antes de habilitar inferência local; caso contrário, o `DeviceCapabilityEvaluator` encaminha automaticamente para o servidor GPU em nuvem.

## 4. Segurança e Implantação em Nuvem

- Defina `VOZMUSICA_API_KEY` no servidor (`.env`) e informe a mesma chave na engrenagem do app para proteger o backend via cabeçalho `X-API-Key`.
- Utilize HTTPS (TLS) em produção (ex.: reverse proxy Caddy/Nginx ou túnel seguro).
- Para GPUs NVIDIA (RunPod, Lambda, GCP L4/T4/A10G, AWS g5), o `backend/Dockerfile` já vem preparado com CUDA 12.4.
