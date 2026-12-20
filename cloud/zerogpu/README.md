---
title: LocalMusicAI ZeroGPU Diagnostic
emoji: 🎵
colorFrom: orange
colorTo: yellow
sdk: gradio
app_file: app.py
python_version: "3.10"
---

# LocalMusicAI – Hugging Face ZeroGPU preparation

This directory is a ready-to-upload Hugging Face Gradio Space. Upload the
contents of this folder (not the folder itself) to a new Space owned by
`Crazycrazycriz`, then select **ZeroGPU** in the Space hardware settings.

## Stage 1: GPU and native-driver diagnostic

The app requests a GPU only after the user presses the test button. It verifies:

- PyTorch can see and execute a CUDA operation.
- The CUDA Driver API (`libcuda.so.1`) can initialize and query the GPU.
- GPU name, VRAM and runtime versions are reported.

This second check is useful for native C++ workloads, but it does not yet prove
that YuE2/GGML's CUDA backend can be built and run.

## Stage 2: YuE2 native-engine test (not enabled yet)

YuE2 is a native C++/GGML program, not a PyTorch pipeline. The Android app's
engine is built CPU-only for ARM64; the server will need a separate Linux x86_64
CUDA build. That binary must be built against the runtime's CUDA libraries and
tested from inside a `@spaces.GPU` function before accepting audio uploads.

The YuE2 server already exposes a queued job API with status polling and
downloadable audio. The planned wrapper will run a single job inside the GPU
allocation, enforce upload/duration limits, and return progress and the MP3.
The Android local engine will remain available as a fallback.

## Important limits

- Current free ZeroGPU quota is **5 GPU minutes per 24 hours** for a free account.
- The standard ZeroGPU allocation is a 48 GB VRAM slice; xlarge uses 96 GB but
  consumes twice the quota.
- A 30-second music remix may exceed the free daily quota. We must measure it;
  this setup does not promise a number of songs per day.
- Do not select paid hardware, buy credits, or configure a paid fallback.
- Never put a Hugging Face access token in this public Space.
- The diagnostic uploads no audio and downloads no model weights.

## Local files

- `app.py` – GPU + direct CUDA driver diagnostic.
- `requirements.txt` – Python dependencies.
- `README.de.md` – German setup and technical notes.
