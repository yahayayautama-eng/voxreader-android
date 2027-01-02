"""Where the time goes, by kind of step. Usage: voice-profile.py <model> <threads>"""
import collections, json, sys
import numpy as np
import onnxruntime as ort
o = ort.SessionOptions(); o.intra_op_num_threads = int(sys.argv[2]); o.inter_op_num_threads = 1; o.enable_profiling = True; o.log_severity_level = 3
s = ort.InferenceSession(sys.argv[1], o, providers=["CPUExecutionProvider"])
rng = np.random.default_rng(1)
tokens = np.concatenate([[0], rng.integers(43, 69, 90), [0]]).astype(np.int64)[None]
style = np.fromfile(sys.argv[3], np.float32).reshape(-1, 511, 1, 256)[0, 92]
names = [i.name for i in s.get_inputs()]
feed = {names[0]: tokens, names[1]: style, names[2]: np.ones(1, np.float32)}
for _ in range(4): out = s.run(None, feed)[0]
total = collections.Counter()
for e in json.load(open(s.end_profiling())):
    if e.get("cat") == "Node" and e["name"].endswith("_kernel_time"): total[e["args"]["op_name"]] += e["dur"] / 4e6
sec = out.size / 24000
print(f"{sys.argv[1].split('/')[-1]} threads {sys.argv[2]}: {sum(total.values()) / sec:.2f} per second of speech ({sec:.1f} s, onnxruntime {ort.__version__}): " + ", ".join(f"{k} {v / sec:.2f}" for k, v in total.most_common(9)))
