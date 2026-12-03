"""Emit numerical ARM64 test inputs for a checksum-verified, approved FP32 candidate."""
import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
import onnxruntime as ort


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("model",type=Path)
    parser.add_argument("sha256")
    parser.add_argument("output",type=Path)
    args = parser.parse_args()
    with args.model.open("rb") as stream:
        if hashlib.file_digest(stream,"sha256").hexdigest() != args.sha256:
            raise ValueError("Candidate SHA-256 differs from its evaluation record")
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    session = ort.InferenceSession(str(args.model),options,providers=["CPUExecutionProvider"])
    input_, = session.get_inputs()
    if input_.name != "ced_embedding" or input_.type != "tensor(float)" or input_.shape != [1,256]:
        raise ValueError("Unexpected ranking input contract")
    samples = [np.zeros(256,dtype=np.float32),np.eye(256,dtype=np.float32)[127],
               np.linspace(-1.,1.,256,dtype=np.float32)]
    examples = []
    for sample in samples:
        logits,vector = session.run(["tag_logits","vector"],{"ced_embedding":sample[None,:]})
        if any(x.dtype != np.float32 or x.ndim != 2 or x.shape[0] != 1 or not np.isfinite(x).all()
               for x in (logits,vector)):
            raise ValueError("Non-FP32 or non-finite ranking result")
        examples.append(dict(input=sample.tolist(),tag_logits=logits[0].tolist(),vector=vector[0].tolist()))
    args.output.write_text(json.dumps(dict(sha256=args.sha256,examples=examples),allow_nan=False)+"\n")


if __name__ == "__main__":
    main()
