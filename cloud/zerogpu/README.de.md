# LocalMusicAI – Vorbereitung des Hugging-Face-ZeroGPU-Servers

Zielkonto: `Crazycrazycriz`

Dieser Ordner ist als Gradio-Space vorbereitet. Nach Ablauf der Kontofrist
werden die **Inhalte dieses Ordners** (nicht der Ordner selbst) in einen neuen
Space hochgeladen. In den Hardware-Einstellungen muss **ZeroGPU** gewählt werden.

## Stufe 1: GPU- und Treibertest

Die GPU wird erst angefordert, wenn der Testknopf gedrückt wird. Der Test prüft:

- PyTorch kann CUDA erkennen und eine echte Matrixberechnung ausführen.
- Der direkte CUDA Driver API-Zugriff über `libcuda.so.1` funktioniert.
- GPU-Modell, VRAM und Runtime-Versionen werden angezeigt.

Der direkte Treibertest ist ein besserer Vorabtest für native C++-Programme,
beweist aber noch nicht, dass die YuE2/GGML-CUDA-Engine bereits läuft.

## Stufe 2: Native YuE2-Engine

Die Android-App verwendet eine native C++/GGML-Engine und wird für ARM64 ohne
CUDA gebaut. Der Server benötigt deshalb einen separaten Linux-x86_64-CUDA-Build.
Dieser muss gegen die CUDA-Laufzeit des ZeroGPU-Systems gebaut und innerhalb
einer `@spaces.GPU`-Funktion getestet werden.

YuE2 bringt bereits eine Job-Warteschlange mit Statusabfrage und Audio-Download
mit. Die geplante Serverhülle soll einen Remix-Auftrag innerhalb der GPU-Zuteilung
ausführen, Upload- und Längenlimits setzen und MP3 samt Fortschritt zurückgeben.
Die lokale Android-Engine bleibt als Fallback erhalten.

## Grenzen und Kostenschutz

- Kostenloses Konto: derzeit **5 GPU-Minuten je 24 Stunden**.
- ZeroGPU `large`: 48 GB VRAM. `xlarge`: 96 GB VRAM, kostet aber doppelt so viel Kontingent.
- Ein 30-Sekunden-Remix kann das Tageskontingent überschreiten. Wir müssen die
  tatsächliche Laufzeit messen; eine feste Anzahl kostenloser Songs ist nicht garantiert.
- Für eigene kostenlose ZeroGPU-Spaces muss das Konto bestätigt und mindestens
  30 Tage alt sein.
- Keine kostenpflichtige Hardware auswählen, keine Credits kaufen und keinen
  kostenpflichtigen Fallback einrichten.
- Niemals einen Hugging-Face-Zugangsschlüssel in diesen öffentlichen Space laden.
- Der jetzige Diagnosetest lädt keine Audiodateien und keine Musikmodelle.

## Dateien

- `app.py` – GPU- und CUDA-Treibertest.
- `requirements.txt` – Python-Abhängigkeiten.
- `README.md` – Hugging-Face-Space-Metadaten und technische Beschreibung.
