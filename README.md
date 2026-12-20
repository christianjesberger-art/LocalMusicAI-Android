# Local Music AI – Android

Offline-first Android music studio prototype (Kotlin + Jetpack Compose).

## Implemented
- Dark charcoal/orange Android UI.
- Audio import through Android's document picker; supported audio is copied into private app storage.
- Local project creation and listing.
- Applio/RVC asset file import into a local voice library.
- Multitrack projects with synchronized preview, start offsets, gain, pan, mute and solo.
- Stereo 16-bit PCM WAV mixdown, processed in small blocks to limit memory use.
- Local MP3 export of the finished mix using the LAME encoder at 192 kbit/s.

## Song remix / generation\n- Studio can select an imported source song, set a new style, mood, lyrics, BPM, duration, vocal type and language, then submit a cover/remix job to an ACE-Step 1.5 server.\n- The app uploads the source audio, polls the server job and downloads the finished audio into the local library. Configure the reachable ACE-Step server URL in the Studio screen. The AI model runs on that server, not on the Android device.\n\n## Current export limits
- The multitrack renderer currently accepts uncompressed PCM WAV sources (16-bit, mono or stereo, 8–192 kHz).
- MP3 export first renders the same WAV mix and then encodes it locally to 192 kbit/s MP3.
- MP3, FLAC and M4A source decoding/conversion for multitrack rendering is not yet included.
- Music generation, actual RVC inference and stem separation are not yet implemented. Importing model files does not mean they are executable; mobile runtime compatibility and performance must be verified on the target device.

## Build
JDK 17, Gradle 8.10.2, Android SDK 35. Run `gradle assembleDebug`.
