"""Stores a voice model's numbers in half the space. They are widened again when the phone loads the model, so it
runs at full precision: on ARM processors that is quicker than the int8 model and has no whine.
Usage: half-voice.py <model.onnx> <smaller.onnx>"""
import sys
import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

model = onnx.load(sys.argv[1])
graph = model.graph
casts, kept = [], []
for weight in graph.initializer:
    if weight.data_type == TensorProto.FLOAT and int(np.prod(weight.dims)) > 1024:
        values = numpy_helper.to_array(weight)
        if np.abs(values).max() < 65000:
            small = numpy_helper.from_array(values.astype(np.float16), weight.name + "_half")
            kept.append(small)
            casts.append(helper.make_node("Cast", [small.name], [weight.name], to=TensorProto.FLOAT, name=weight.name + "_widen"))
            continue
    kept.append(weight)
nodes = list(graph.node)
del graph.initializer[:], graph.node[:]
graph.initializer.extend(kept)
graph.node.extend(casts + nodes)
onnx.save(model, sys.argv[2])
print(f"{len(casts)} of {len(kept)} weights stored in half the space")
