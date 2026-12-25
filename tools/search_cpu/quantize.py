import sys, pathlib
from onnxruntime.quantization import quantize_dynamic, QuantType
src, out = sys.argv[1], pathlib.Path(sys.argv[2])
for name, reduced in (('full8', False), ('safe7', True)):
    (out / name).mkdir(parents=True, exist_ok=True)
    quantize_dynamic(src, out / name / 'model.onnx', weight_type=QuantType.QInt8, reduce_range=reduced, use_external_data_format=False)
    print(name, (out / name / 'model.onnx').stat().st_size)
