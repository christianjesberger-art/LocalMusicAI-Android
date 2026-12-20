# Local Music AI – Android

Android music studio (Kotlin + Jetpack Compose), designed to keep editing and project files on the phone.

## Implemented
- Dark charcoal/orange Android UI.
- Audio import through Android's document picker; supported audio is copied into private app storage.
- Local project creation and listing.
- Applio/RVC asset file import into a local voice library.
- Multitrack projects with synchronized preview, start offsets, gain, pan, mute and solo.
- Stereo 16-bit PCM WAV mixdown, processed in small blocks to limit memory use.
- Local MP3 export of the finished mix using the LAME encoder at 192 kbit/s.

## Song generation and remix from Android
- Studio supports creating a song from style tags and lyrics, or remixing an imported audio file with new style and lyrics.
- The phone connects directly to fal.ai hosted ACE-Step endpoints. No desktop computer, local ACE-Step server, or home-network address is needed.
- Enter a personal fal.ai API key in Studio. The key is encrypted at rest using Android Keystore (AES-GCM) and is not embedded in the APK or repository.
- Source audio is uploaded to fal's CDN before audio-to-audio generation. CDN files are publicly readable by default; do not upload private or sensitive recordings.
- Generated audio is downloaded into the app's local audio library.
- fal.ai currently lists approximately $0.0002 per second of generated audio. Check current provider pricing and account limits before use.
- Internet access is required for generation. Editing, playback, local projects, WAV mixdown and MP3 export remain on-device.

## Current limitations
- The published fal.ai audio-to-audio schema exposes style tags, lyrics and source audio; BPM, vocal type and language are currently included as prompt tags rather than dedicated controls.
- Multitrack rendering currently accepts uncompressed PCM WAV sources (16-bit, mono or stereo, 8–192 kHz).
- MP3, FLAC and M4A source decoding/conversion for multitrack rendering is not yet included.
- Actual RVC inference, stem separation and track DSP effects (EQ/reverb/echo) are not yet implemented. Importing model files does not mean they are executable.

## Build
JDK 17, Gradle 8.10.2, Android SDK 35. Run `gradle assembleDebug`.
