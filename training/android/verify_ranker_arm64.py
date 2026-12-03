"""Verify a frozen Aurelis candidate against its PyTorch checkpoint on native ARM64."""
import argparse
import hashlib
import json
from pathlib import Path
import platform
import resource
import time

import numpy as np
import onnxruntime as ort
import torch

from ranking import Ranker


def verify_hash(path, expected):
    with path.open("rb") as stream:
        if hashlib.file_digest(stream,"sha256").hexdigest()!=expected:
            raise ValueError(f"Private artifact hash differs: {path.name}")


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("model",type=Path)
    parser.add_argument("model_sha")
    parser.add_argument("checkpoint",type=Path)
    parser.add_argument("checkpoint_sha")
    args=parser.parse_args()
    if platform.machine() not in {"aarch64","arm64"}:
        raise RuntimeError("Native ARM64 is required")
    verify_hash(args.model,args.model_sha)
    verify_hash(args.checkpoint,args.checkpoint_sha)
    torch.set_num_threads(1)
    checkpoint=torch.load(args.checkpoint,map_location="cpu",weights_only=True)
    cfg=checkpoint["generation"]
    if (cfg["method"],cfg["seed"])!=("balanced",2603):
        raise ValueError("Checkpoint does not match the selected balanced seed")
    source=Ranker(len(checkpoint["tags"]),cfg["method"],cfg.get("width")).eval()
    source.load_state_dict(checkpoint["best"]["state"])
    opts=ort.SessionOptions()
    opts.intra_op_num_threads=opts.inter_op_num_threads=1
    runtime=ort.InferenceSession(str(args.model),opts,providers=["CPUExecutionProvider"])
    info,=runtime.get_inputs()
    if (info.name,info.type,info.shape)!=("ced_embedding","tensor(float)",[1,256]):
        raise ValueError("ARM64 input contract mismatch")
    if [(node.name,node.type) for node in runtime.get_outputs()] != [
            ("tag_logits","tensor(float)"),("vector","tensor(float)")]:
        raise ValueError("ARM64 output contract mismatch")
    generator=np.random.default_rng(2603)
    samples=generator.normal(size=(128,256)).astype("float32")
    samples/=np.linalg.norm(samples,axis=1,keepdims=True)
    samples[0].fill(0.)
    deviations=[]
    elapsed=[]
    with torch.inference_mode():
        for x in samples[:10]:
            runtime.run(None,{"ced_embedding":x[None,:]})
        for x in samples:
            data=x[None,:]
            begin=time.perf_counter()
            outputs=runtime.run(None,{"ced_embedding":data})
            elapsed.append((time.perf_counter()-begin)*1000)
            for actual,expected in zip(outputs,source(torch.from_numpy(data)),strict=True):
                ref=expected.numpy()
                np.testing.assert_allclose(actual,ref,atol=1e-4,rtol=1e-4)
                deviations.append(float(np.max(np.abs(actual-ref))))
    print(json.dumps(dict(architecture=platform.machine(),os=platform.system(),provider=runtime.get_providers(),
                          torch=torch.__version__,ort=ort.__version__,model_sha256=args.model_sha,
                          checkpoint_sha256=args.checkpoint_sha,threads=1,cases=len(samples),
                          parameters=sum(p.numel() for p in source.parameters()),
                          max_abs_error=max(deviations),ptime_ms_p50=float(np.median(elapsed)),
                          ptime_ms_p95=float(np.quantile(elapsed,.95)),
                          process_peak_rss_kib=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss),allow_nan=False))


if __name__=="__main__":
    main()
