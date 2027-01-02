"""How quickly this computer makes speech: one line per model and number of threads. Below 1.0 keeps up with listening.
Usage: voice-speed.py <voice folder> <model.onnx> <threads>"""
import os, resource, sys, time
import sherpa_onnx
import numpy as np
folder, model, threads = sys.argv[1], sys.argv[2], int(sys.argv[3])
TEXT = ["The river had frozen in a single night.", "He did not look back, and nobody in the village spoke for a long time after that.",
        "The crew sat on the stones and talked about the price of rope.", "Then the wind turned."]
t = time.time()
tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
    kokoro=sherpa_onnx.OfflineTtsKokoroModelConfig(model=model, voices=f"{folder}/voices.bin", tokens=f"{folder}/tokens.txt", data_dir=f"{folder}/espeak-ng-data"),
    num_threads=threads, provider="cpu")))
load = time.time() - t
tts.generate("Warm up.", sid=0)
made = took = 0; edges = []
for _ in range(2):
    for line in TEXT:
        t = time.time(); a = tts.generate(line, sid=0, speed=1.0); took += time.time() - t
        s = np.array(a.samples); made += len(s) / a.sample_rate
        loud = np.flatnonzero(np.abs(s) > 0.01); edges.append((loud[0] / a.sample_rate, (len(s) - loud[-1]) / a.sample_rate))
lead, tail = np.mean(edges, axis=0)
f = np.abs(np.fft.rfft(s)); hz = np.fft.rfftfreq(len(s), 1 / a.sample_rate)
whine = 20 * np.log10(f[(hz > 4790) & (hz < 4810)].max() / np.median(f[(hz > 4500) & (hz < 5100)]))
print(f"{os.path.basename(model):18s} threads {threads}: {took / made:.2f} s of work per second of speech | loaded in {load:.1f} s, {resource.getrusage(resource.RUSAGE_SELF).ru_maxrss // 1024} MB | silence before {lead:.2f} s, after {tail:.2f} s | 4.8 kHz whine {whine:.0f} dB", flush=True)
