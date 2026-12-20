# Local Music AI – Android

Offline-first Android music studio. All projects, recordings and generated songs are stored locally.

## Local AI song generation
- YuE2 3B runs on the Android phone itself through the yue2.cpp / GGML native engine. No desktop computer, cloud inference, account, API key, or per-song fee is required.
- The Studio downloads two model files once: YuE2-3B-Q5_K_M (about 2.62 GB) and YuE2-Vae-F32 (about 530 MB). Downloads resume after interruption and are checked with SHA-256.
- After the one-time model download, song generation works offline. The model weights are published under CC BY-NC 4.0: free for non-commercial use with attribution; commercial use requires separate permission.
- The engine is built for ARM64 Android and starts inside the app process. The initial CPU backend is selected for broad compatibility; GPU acceleration is not yet enabled.
- Full-song generation accepts style tags, lyrics, duration and vocal/instrumental prompts. BPM, language and voice type are included in the style prompt rather than independent hard controls.

## Existing studio
- Dark charcoal/orange Compose UI.
- Audio import, playback, local projects and Applio/RVC asset storage.
- Multitrack projects with synchronized preview, start offsets, gain, pan, mute and solo.
- Stereo 16-bit PCM WAV mixdown and local MP3 export.

## Current limitations
- YuE2 source-audio remix requires additional transcription/tokenization models and is not yet wired into this first local generation integration.
- Actual RVC inference, stem separation and track DSP effects (EQ/reverb/echo) are not yet implemented.
- The model needs several GB of storage and substantial free RAM; keep the phone cool and begin with shorter songs. Generation can take several minutes or longer.
- YuE2 model weights are CC BY-NC 4.0. This build is not licensed for commercial use of those weights.

## Build
GitHub Actions uses JDK 17, Android SDK 35 and NDK 27.2.12479018. The native engine source and GGML submodule are pinned to known revisions in `engine/build-android.sh`.
