# VozMusica AI Engine - Backend Dockerfile
FROM nvidia/cuda:12.4.1-runtime-ubuntu22.04

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    VOZMUSICA_DATA_DIR=/app/data \
    VOZMUSICA_MODELS_DIR=/app/models

RUN apt-get update && apt-get install -y --no-install-recommends \
    python3.11 python3.11-venv python3-pip \
    ffmpeg libsndfile1 sox git curl \
    && rm -rf /var/lib/apt/lists/* \
    && ln -sf /usr/bin/python3.11 /usr/bin/python3

WORKDIR /app

COPY requirements-core.txt requirements.txt ./
RUN pip3 install --upgrade pip && \
    pip3 install -r requirements-core.txt && \
    pip3 install torch torchaudio --index-url https://download.pytorch.org/whl/cu124 && \
    pip3 install demucs librosa torchcrepe praat-parselmouth pyloudnorm faiss-cpu onnxruntime-gpu transformers huggingface-hub safetensors einops

COPY app ./app
COPY scripts ./scripts

RUN mkdir -p /app/data/voices /app/data/jobs /app/models/rvc /app/models/hubert /app/models/rmvpe /app/models/demucs

EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --retries=3 \
    CMD curl -f http://localhost:8000/api/v1/health || exit 1

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000", "--workers", "1"]
