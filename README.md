# Local Music AI – Android

Ein vollständig lokales Android-Musikstudio mit dunklem Anthrazit- und Orangendesign.

## Geplante Module
- Song Studio: Songideen, Lyrics, Stil- und Generierungsparameter
- Remix Studio: Audioimport und später lokale Umwandlungsmodelle
- KI-Stimmen: lokale RVC-Stimmenbibliothek (Applio-kompatible Modellimporte, sofern Format/Engine unterstützt)
- Stem-Trennung und Mehrspur-Editor
- lokale Projekte, Downloads und Exporte

## Entwicklungsstatus
Dies ist der erste Android-Grundaufbau. Die Oberfläche und Navigation werden zuerst stabil aufgebaut. Musikgenerierung, RVC-Inferenz und Stem-Trennung werden anschließend als getrennte, austauschbare lokale Engine-Module integriert und auf realen Geräten getestet. Es wird keine Cloud-Verarbeitung vorausgesetzt.

## Build
Der GitHub Actions Workflow baut bei Push und Pull Request eine Debug-APK. Die APK liegt nach erfolgreichem Lauf unter den Workflow-Artefakten.

## Technische Basis
- Kotlin
- Jetpack Compose / Material 3
- minSdk 26
- lokale Speicherung
