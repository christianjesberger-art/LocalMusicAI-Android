# Local Music AI – Android

Offline-first Android music studio prototype (Kotlin + Jetpack Compose).

## Implemented in this baseline
- Dark charcoal/orange Android UI.
- Audio import through Android's document picker; supported audio is copied into private app storage.
- Local project creation and listing.
- Applio/RVC asset file import (.pth, .index, .onnx, .json, .txt, .yaml, .yml) into a local voice library.
- GitHub Actions debug APK workflow.

## Not yet implemented
Music generation, actual RVC inference, stem separation, multitrack editing/DSP and audio encoding. Importing model files does not mean they are executable; mobile runtime compatibility and performance must be verified on the target device.

## Build
JDK 17, Gradle 8.10.2, Android SDK 35. Run `gradle assembleDebug`.
