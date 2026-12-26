# VozMusica — Conversão de Voz Musical com IA

Aplicativo Android nativo (Kotlin + Jetpack Compose) e motor de IA em Python (FastAPI + Demucs + RMVPE + RVC v2/ONNX + FFmpeg) especializados **exclusivamente** em conversão de voz musical: importar uma música original, cadastrar a própria voz, substituir apenas os vocais mantendo 100% do instrumental original, ouvir em comparação A/B sincronizada e exportar em **MP3 320 kbps CBR** ou **WAV 24-bit / 16-bit Lossless**.

Sem redes sociais, sem streaming, sem anúncios e sem processamento simulado.

## Download Direto do APK (Android 5.0–16)

- **[Baixar VozMusica-1.0.0-debug.apk (41 MB)](https://github.com/okaradasverdades-lab/VozMusica/raw/main/releases/VozMusica-1.0.0-debug.apk)**
- **Página do arquivo**: [releases/VozMusica-1.0.0-debug.apk](https://github.com/okaradasverdades-lab/VozMusica/blob/main/releases/VozMusica-1.0.0-debug.apk)
- **SHA-256**: `d154a6541ced79590c177951e8d1333cf6f53a719383e721982ddbfeba366574`
- **Arquiteturas**: universal (`arm64-v8a`, `armeabi-v7a`, `x86_64`)

## Estrutura do Projeto

- `android/` — Aplicativo Android (`minSdk = 21` / Android 5.0 até `targetSdk = 36` / Android 16)
  - Abas exclusivas: **Música**, **Voz**, **Converter**, **Ouvir**, **Exportar**
  - Gravador vocal real PCM 44.1 kHz / 16-bit mono → WAV com medidor RMS e detecção de clipping
  - Player A/B sincronizado (Media3 ExoPlayer): Original / Convertida / Instrumental / Voz Convertida
  - Exportação via `MediaStore` (API 29+) e `Music/VozMusica/` (API 21–28)
  - Avaliação automática de hardware (`DeviceCapabilityEvaluator`) + hook real **ONNX Runtime Mobile**
- `backend/` — Motor real de processamento em nuvem GPU/CPU (FastAPI + Docker CUDA)
  - Separação vocal/instrumental: **Demucs** (`htdemucs_ft` / `htdemucs` / `mdx_extra_q`)
  - Extração de pitch (F0): **RMVPE** → **TorchCrepe** → **Praat Harvest** → **librosa pYIN** → **YIN DSP**
  - Conversão vocal: **RVC v2** (ContentVec/HuBERT + NSF-HiFiGAN + FAISS) ou **ONNX Runtime**
  - Recombinação exata por amostra (preserva 100% do instrumental, equalização de volume ativo, dinâmica/respiração original e limitador transparente em `-1.0 dBFS`)
  - Exportação real via FFmpeg (`libmp3lame -b:a 320k -compression_level 0`, `pcm_s24le`, `pcm_s16le`)
- `docs/ARQUITETURA.md` — Detalhes técnicos do pipeline, compatibilidade API 21–36 e guia de implantação.

## Início Rápido

### 1. Subir o Backend de IA (Servidor GPU recomendado)

```bash
cd backend
cp .env.example .env
docker compose up --build -d
# Baixar pesos oficiais (HuBERT/ContentVec, RMVPE e Demucs htdemucs_ft)
docker compose exec vozmusica-api python3 scripts/setup_models.py
```

### 2. Preparar o Modelo da Sua Voz (RVC v2)

1. Crie o perfil e envie gravações pelo app (ou via `POST /api/v1/voices/{id}/samples`).
2. Prepare o dataset segmentado:
   ```bash
   python3 backend/scripts/train_rvc.py --voice-id <VOICE_ID> --epochs 200 --sample-rate 40000
   ```
3. Treine o checkpoint `.pth` (e `.index` FAISS) no pipeline RVC v2 na sua GPU e envie ao perfil via app (*Vincular modelo RVC treinado*) ou `POST /api/v1/voices/{id}/model`.

### 3. Compilar o APK Android

```bash
cd android
gradle assembleDebug
```

O APK será gerado em `android/app/build/outputs/apk/debug/app-debug.apk`.
No app, toque no ícone de engrenagem no topo e informe o endereço do seu servidor (ex.: `https://sua-gpu.exemplo.com/`).

### 4. Executar Testes Reais

```bash
# Backend (FFmpeg MP3 320k / WAV, VAD vocal, F0 YIN com vibrato, recombinação fiel e API)
cd backend && PYTHONPATH=. pytest -v

# Android (testes unitários)
cd android && gradle testDebugUnitTest
```
