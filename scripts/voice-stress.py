"""Speaks many lines and looks for the faults the small voice has had on ARM: a line full of noise, or one cut short.
Usage: voice-stress.py <voice folder> <model> <threads>"""
import sys
import numpy as np, sherpa_onnx, itertools
folder, model, threads = sys.argv[1], sys.argv[2], int(sys.argv[3])
tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
    kokoro=sherpa_onnx.OfflineTtsKokoroModelConfig(model=model, voices=f"{folder}/voices.bin", tokens=f"{folder}/tokens.txt", data_dir=f"{folder}/espeak-ng-data"),
    num_threads=threads, provider="cpu")))
who = ["The ferryman", "Nobody in the village", "An old friend of my mother's", "She", "The captain, who had not slept,"]
did = ["walked across the ice with a lantern", "asked what the noise had been", "said nothing", "counted the money twice and put it back in the drawer", "waited"]
when = ["before the sun was up.", "in 1947!", "for a long time after that, though it was late and the others had gone home.", "again?", "until three."]
bad = lines = 0
for i, (a, b, c) in enumerate(itertools.product(who, did, when)):
    s = np.abs(np.array(tts.generate(f"{a} {b} {c}", sid=i % 11, speed=1.0).samples)); lines += 1
    pinned = (s > 0.985).mean(); level = np.sqrt((s ** 2).mean())
    if pinned > 0.002 or not 0.01 < level < 0.3 or len(s) < 12000 or not np.isfinite(s).all():
        bad += 1; print("BAD:", a, b, c, i % 11, f"{pinned:.3f} {level:.3f} {len(s)}")
print(f"{model.split('/')[-1]}: {lines} lines spoken, {bad} bad")
