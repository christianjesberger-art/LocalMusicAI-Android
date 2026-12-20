# LocalMusicAI – Vorbereitung des Hugging-Face-ZeroGPU-Servers

Zielkonto: `Crazycrazycriz`

Dieser Ordner enthält einen kleinen ersten ZeroGPU-Test. Er prüft, ob der Space
eine GPU zugeteilt bekommt und eine echte PyTorch-CUDA-Berechnung ausführen kann.
Er behauptet ausdrücklich noch nicht, dass YuE2 bereits kompatibel ist.

## Einrichtung nach Ablauf der Kontofrist

Sobald Hugging Face das Konto zulässt (bestätigte E-Mail und mindestens 30 Tage
Kontenalter), einen **Gradio-Space** erstellen und **ZeroGPU** als Hardware wählen.
Dann die drei Dateien aus diesem Ordner hochladen. Der Test-Space kann öffentlich
bleiben: Er nimmt keine Audiodateien, Zugangsdaten oder privaten Daten entgegen.

Die GPU wird erst beim Tippen auf **GPU-Test starten** angefordert. Die Funktion
fordert höchstens 30 Sekunden GPU-Laufzeit an.

## Was der Test nachweist

- Gradio-Space startet.
- ZeroGPU stellt einer markierten Funktion eine CUDA-GPU bereit.
- Eine echte CUDA-Matrixberechnung funktioniert.
- GPU-Modell, VRAM und CUDA-/PyTorch-Version werden angezeigt.

## Was noch offen ist

Die YuE2-Engine der Android-App ist ein natives C++/GGML-Programm. Ein
erfolgreicher PyTorch-Test beweist nicht, dass dieses native Programm die
ZeroGPU-Karte nutzen kann. Dafür ist ein separater Test mit der nativen Engine
notwendig. Erst danach wird die Android-App mit dem Server verbunden.

## Kosten-Schutz

- Keine kostenpflichtige Space-Hardware auswählen.
- Keine Guthaben oder Credits kaufen.
- Keinen kostenpflichtigen Fallback einrichten.
- Niemals einen Hugging-Face-Zugangsschlüssel in diesen öffentlichen Space laden.
- Der Test startet keine Musikgenerierung und wiederholt sich nicht automatisch.
