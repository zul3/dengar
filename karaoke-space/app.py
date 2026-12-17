"""Dengar karaoke maker: removes the singer from a song with Demucs (MIT licence).

Runs on a free Hugging Face Space with ZeroGPU hardware. Dengar uploads one song,
this app returns the instrumental (minus one) as an Opus file.
"""
import os
import subprocess
import tempfile

import gradio as gr
import numpy as np
import torch
from demucs.apply import apply_model
from demucs.pretrained import get_model

try:
    import spaces  # present on ZeroGPU Spaces
    gpu = spaces.GPU(duration=120)
except ImportError:  # plain CPU Space or a PC: same code, just slower
    def gpu(fn):
        return fn

MODEL = get_model("htdemucs")
MODEL.eval()
SR = MODEL.samplerate


def decode(path):
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", path, "-f", "f32le", "-ac", "2", "-ar", str(SR), "-"],
        check=True, capture_output=True,
    ).stdout
    pcm = np.frombuffer(raw, dtype=np.float32).copy().reshape(-1, 2).T
    return torch.from_numpy(pcm)


@gpu
def remove_vocals(wav):
    device = "cuda" if torch.cuda.is_available() else "cpu"
    model = MODEL.to(device)
    ref = wav.mean(0)
    mean, std = ref.mean(), ref.std() + 1e-8
    x = ((wav - mean) / std)[None].to(device)
    with torch.no_grad():
        out = apply_model(model, x, device=device, shifts=1, split=True, overlap=0.25, progress=False)[0]
    out = out * std + mean
    keep = [i for i, name in enumerate(model.sources) if name != "vocals"]
    return out[keep].sum(0).cpu()


def make_karaoke(song, bitrate):
    if song is None:
        raise gr.Error("No song received")
    path = song if isinstance(song, str) else song.name
    inst = remove_vocals(decode(path))
    pcm = inst.clamp(-1, 1).T.contiguous().numpy().astype(np.float32)
    kbps = "160k" if str(bitrate).strip() == "160" else "64k"
    out = os.path.join(tempfile.mkdtemp(), "karaoke.ogg")
    subprocess.run(
        ["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ac", "2", "-ar", str(SR), "-i", "-",
         "-c:a", "libopus", "-b:a", kbps, out],
        input=pcm.tobytes(), check=True,
    )
    return out


with gr.Blocks(title="Dengar karaoke maker") as demo:
    gr.Markdown("## Dengar karaoke maker\nUpload a song to get it without the singer. Dengar uses this page for you.")
    song = gr.File(label="Song", type="filepath")
    bitrate = gr.Textbox(value="64", label="Bitrate in kbps (64 or 160)")
    go = gr.Button("Remove vocals", variant="primary")
    result = gr.File(label="Karaoke version")
    go.click(make_karaoke, inputs=[song, bitrate], outputs=result, api_name="karaoke", concurrency_limit=1)

demo.queue(max_size=20).launch()
