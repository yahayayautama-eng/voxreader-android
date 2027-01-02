import sys
from onnxruntime.quantization import quantize_dynamic, QuantType
quantize_dynamic(sys.argv[1], sys.argv[2], op_types_to_quantize=["MatMul", "Gemm"], weight_type=QuantType.QInt8 if len(sys.argv) < 4 else QuantType.QUInt8)
