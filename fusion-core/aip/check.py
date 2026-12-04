"""Compare new FP32 outputs on ARM64 against PyTorch fixtures made during training."""
import json
from pathlib import Path
import sys

import numpy as np
import onnxruntime as ort


def check(root, directory):
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    results = {}
    for name in ("fusion", "eq"):
        fixture = json.loads((directory / f"{name}-fixture.json").read_text())
        session = ort.InferenceSession(str(root / name / f"{name}.onnx"), sess_options=options,
                                       providers=["CPUExecutionProvider"])
        output_names = list(fixture["outputs"])
        inputs = {key: np.asarray(value, dtype=np.float32) for key, value in fixture["inputs"].items()}
        predicted = session.run(output_names, inputs)
        del session
        errors = {}
        for key, array in zip(output_names, predicted, strict=True):
            expected = np.asarray(fixture["outputs"][key], dtype=np.float32)
            np.testing.assert_allclose(array, expected, rtol=1e-4, atol=7e-5)
            errors[key] = float(np.abs(array - expected).max())
        results[name] = errors
    print(json.dumps(results, sort_keys=True))


if __name__ == "__main__":
    check(Path(sys.argv[1]), Path(sys.argv[2]))
