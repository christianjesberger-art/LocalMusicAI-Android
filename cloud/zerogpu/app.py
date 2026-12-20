import gradio as gr
import spaces
import torch
import time


@spaces.GPU(duration=30)
def check_gpu():
    started = time.time()
    try:
        if not torch.cuda.is_available():
            return "GPU-Test fehlgeschlagen: CUDA ist in der ZeroGPU-Funktion nicht verfügbar."
        device = torch.cuda.get_device_properties(0)
        # A small real CUDA operation verifies that the allocated device is usable.
        a = torch.randn((1024, 1024), device="cuda")
        b = torch.randn((1024, 1024), device="cuda")
        c = a @ b
        torch.cuda.synchronize()
        seconds = time.time() - started
        return (
            "ZeroGPU-Test erfolgreich.\n"
            f"GPU: {device.name}\n"
            f"VRAM laut Runtime: {device.total_memory / (1024 ** 3):.1f} GB\n"
            f"PyTorch: {torch.__version__}\n"
            f"CUDA: {torch.version.cuda}\n"
            f"Test: 1024x1024 Matrixmultiplikation erfolgreich ({seconds:.2f} s).\n"
            "Hinweis: Dieser Test bestätigt PyTorch-CUDA, aber noch nicht die Kompatibilität "
            "der nativen YuE2-C++-Engine."
        )
    except Exception as exc:
        return f"GPU-Test fehlgeschlagen: {type(exc).__name__}: {exc}"


with gr.Blocks(title="LocalMusicAI – ZeroGPU Test") as demo:
    gr.Markdown(
        "# LocalMusicAI – kostenloser GPU-Kompatibilitätstest\n"
        "Dieser Test prüft nur, ob Hugging Face ZeroGPU eine CUDA-Aufgabe ausführen kann. "
        "Es werden keine Audiodateien hochgeladen und keine Musikmodelle geladen."
    )
    run = gr.Button("GPU-Test starten", variant="primary")
    result = gr.Textbox(label="Testergebnis", lines=8, interactive=False)
    run.click(check_gpu, outputs=result)
    gr.Markdown(
        "Der Test verbraucht GPU-Kontingent nur, wenn du auf den Knopf drückst. "
        "Ein erfolgreicher Test ist noch kein Nachweis, dass YuE2 bereits läuft."
    )

if __name__ == "__main__":
    demo.launch()
