# LocalMusicAI – Hugging Face ZeroGPU preparation

This directory contains a deliberately small first-stage ZeroGPU Space. It checks
whether a Space owned by the user can allocate a ZeroGPU device and execute a real
PyTorch CUDA operation. It does **not** claim that YuE2 is already compatible.

## Account / Space

Target Hugging Face account: `Crazycrazycriz`

After the account meets Hugging Face's current eligibility rules (verified email
and account older than 30 days), create a **Gradio** Space and select **ZeroGPU**
as its hardware. Upload the three files from this directory. The Space can remain
public because this diagnostic accepts no audio, secrets, or user data.

The GPU is allocated only after pressing **GPU-Test starten**. The decorated
function requests 30 seconds maximum. Actual quota usage is based on allocated
GPU time and Hugging Face's current policy.

## What this test proves

- The Space starts with the Gradio SDK.
- ZeroGPU grants a CUDA device to a decorated function.
- A real CUDA matrix operation succeeds.
- Runtime GPU name, VRAM and CUDA/PyTorch versions are reported.

## What it does not prove

The Android app's YuE2 engine is a native C++/GGML executable. Hugging Face
documents ZeroGPU primarily for Gradio and PyTorch workloads. A successful
PyTorch test does not prove that the native YuE2 CUDA binary can access the
allocated device or that its CUDA libraries can be built and loaded there.
That requires a separate native-engine test before connecting the app.

## No-cost safeguards

- Do not select paid Space hardware.
- Do not add billing credits.
- Do not add a paid fallback.
- Do not upload a Hugging Face access token to this public Space.
- The diagnostic has no automatic retry loop and performs no music generation.

## Planned integration

Once native YuE2 compatibility is demonstrated, the Space can be extended with
a queued remix API: upload source audio, submit style/lyrics/section settings,
poll job progress, and download the generated MP3. The Android local engine
remains available as a fallback. No client integration should be enabled before
the server-side native test passes.
