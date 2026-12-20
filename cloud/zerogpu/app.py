import ctypes
import gradio as gr
import spaces
import torch
import time


def probe_cuda_driver():
    """Probe the CUDA Driver API directly, independently of PyTorch."""
    try:
        driver = ctypes.CDLL("libcuda.so.1")
        device = ctypes.c_int()
        init = driver.cuInit
        init.argtypes = [ctypes.c_uint]
        init.restype = ctypes.c_int
        get_device = driver.cuDeviceGet
        get_device.argtypes = [ctypes.POINTER(ctypes.c_int), ctypes.c_int]
        get_device.restype = ctypes.c_int
        get_name = driver.cuDeviceGetName
        get_name.argtypes = [ctypes.c_char_p, ctypes.c_int, ctypes.c_int]
        get_name.restype = ctypes.c_int
        get_memory = driver.cuDeviceTotalMem_v2
        get_memory.argtypes = [ctypes.POINTER(ctypes.c_size_t), ctypes.c_int]
        get_memory.restype = ctypes.c_int

        code = init(0)
        if code != 0:
            return f"CUDA Driver API nicht initialisierbar (cuInit={code})."
        code = get_device(ctypes.byref(device), 0)
        if code != 0:
            return f"CUDA-Gerät über Driver API nicht erreichbar (cuDeviceGet={code})."
        name = ctypes.create_string_buffer(256)
        code = get_name(name, len(name), device.value)
        if code != 0:
            return f"GPU-Name konnte über Driver API nicht gelesen werden (Code {code})."
        memory = ctypes.c_size_t()
        code = get_memory(ctypes.byref(memory), device.value)
        if code != 0:
            return f"GPU-Speicher konnte über Driver API nicht gelesen werden (Code {code})."
        return (
            "Direkter CUDA Driver API-Zugriff erfolgreich.\n"
            f"Gerät: {name.value.decode(errors='replace')}\n"
            f"Gerätespeicher: {memory.value / (1024 ** 3):.1f} GB"
        )
    except Exception as exc:
        return f"Direkter CUDA Driver API-Test nicht verfügbar: {type(exc).__name__}: {exc}"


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
        driver_result = probe_cuda_driver()
        seconds = time.time() - started
        return (
            "ZeroGPU-Test erfolgreich.\n"
            f"PyTorch-GPU: {device.name}\n"
            f"PyTorch-VRAM: {device.total_memory / (1024 ** 3):.1f} GB\n"
            f"PyTorch: {torch.__version__}\n"
            f"CUDA: {torch.version.cuda}\n"
            f"Matrixmultiplikation: erfolgreich ({seconds:.2f} s).\n\n"
            f"{driver_result}\n\n"
            "Wichtig: Der Driver-API-Test ist ein stärkerer Vorabtest für native CUDA-Programme, "
            "beweist aber noch nicht, dass YuE2/GGML korrekt gebaut und ausgeführt werden kann."
        )
    except Exception as exc:
        return f"GPU-Test fehlgeschlagen: {type(exc).__name__}: {exc}"


with gr.Blocks(title="LocalMusicAI – ZeroGPU Test") as demo:
    gr.Markdown(
        "# LocalMusicAI – kostenloser GPU-Kompatibilitätstest\n"
        "Der Test prüft PyTorch-CUDA und den direkten CUDA Driver API-Zugriff. "
        "Es werden keine Audiodateien hochgeladen und keine Musikmodelle geladen."
    )
    run = gr.Button("GPU-Test starten", variant="primary")
    result = gr.Textbox(label="Testergebnis", lines=12, interactive=False)
    run.click(check_gpu, outputs=result)
    gr.Markdown(
        "Die GPU wird nur angefordert, wenn du den Testknopf drückst. "
        "Dieser kurze Test verbraucht etwas vom persönlichen Tageskontingent. "
        "Ein erfolgreicher Test ist noch kein Nachweis, dass YuE2 bereits läuft."
    )

if __name__ == "__main__":
    demo.launch()
