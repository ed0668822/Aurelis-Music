"""Frozen external diagnostic only: never fit or export a model."""
import json
from pathlib import Path
import subprocess
import sys

import numpy as np
import torch
from torch.nn import functional as F

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"models"))
sys.path.insert(0,str(ROOT/"kaggle"))
sys.path.insert(0,str(ROOT/"preprocessing"))
from ranking import Ranker, digest
from ranking_refine import paired
from features import encoder


def load_model(path, sha, seed):
    if digest(path) != sha:
        raise ValueError("Frozen checkpoint checksum mismatch")
    ckpt = torch.load(path,map_location="cpu",weights_only=True)
    gen = ckpt["generation"]
    if gen["method"] != "balanced" or gen["seed"] != seed:
        raise ValueError("Frozen checkpoint identity mismatch")
    model = Ranker(len(ckpt["tags"]),gen["method"],gen.get("width")).eval()
    model.load_state_dict(ckpt["best"]["state"])
    return model


def main(folder):
    torch.set_num_threads(4)
    plan = json.loads((ROOT/"configs"/"external-intensive-evaluation.json").read_text())
    rows = json.loads((folder/"verified_sample.json").read_text())
    if len(rows)!=128 or len({r["artist"] for r in rows})!=128:
        raise ValueError("Expected 128 distinct artist identities")
    session = encoder(folder/"ced_mini.onnx")
    vectors = []
    for row in rows:
        audio = folder/"verified_audio"/f"{row['track']}.mp3"
        if digest(audio) != row["sha256"]:
            raise ValueError("Verified sample audio mismatch")
        raw = subprocess.check_output(["ffmpeg","-nostdin","-v","error","-t","30","-i",str(audio),
                                       "-ac","1","-ar","16000","-f","f32le","-"])
        pcm = np.frombuffer(raw,dtype="<f4").clip(-1,1)
        clips = []
        for start in row["offsets_seconds"]:
            x = pcm[start*16000:(start+10)*16000][None,:]
            if x.shape != (1,160000):
                raise ValueError("Incomplete external clip")
            y, = session.run(["embedding"],{"waveform":x})
            if y.shape != (1,256) or not np.isfinite(y).all() or abs(np.linalg.norm(y)-1)>1e-4:
                raise ValueError("Invalid CED embedding")
            clips.append(y[0])
        vectors.append(np.mean(clips,axis=0))
    vectors = torch.from_numpy(np.asarray(vectors,dtype=np.float32))
    results = {}
    for role in ("validation","test"):
        indices = [i for i,r in enumerate(rows) if r["role"]==role]
        if len(indices)!=64:
            raise ValueError("Insufficient independent artist sample")
        tags = sorted({tag for i in indices for tag in rows[i]["genres"]})
        labels = np.asarray([[tag in rows[i]["genres"] for tag in tags] for i in indices],dtype=np.float32)
        artists = np.array([int(rows[i]["artist"].removeprefix("artist_")) for i in indices])
        x = vectors[indices]
        ced = F.normalize(x,dim=1).numpy()
        metrics = []
        for entry in plan["seeds"]:
            seed = entry["seed"]
            parent = load_model(folder/"approved"/f"checkpoint-{seed}.pt",entry["parent"],seed)
            candidate = load_model(folder/"intensive"/f"checkpoint-{seed}.pt",entry["candidate"],seed)
            with torch.inference_mode():
                original = parent(x)[1].numpy()
                refined = candidate(x)[1].numpy()
            metrics.append(dict(seed=seed,parent_vs_ced=paired(original,ced,labels,artists),
                candidate_vs_ced=paired(refined,ced,labels,artists),
                candidate_vs_parent=paired(refined,original,labels,artists)))
        if any(row["candidate_vs_parent"]["artists"] < 32 for row in metrics):
            raise ValueError("Fewer than 32 independent relevant retrieval queries")
        results[role] = metrics
    print(json.dumps(dict(purpose="external diagnostic; no promotion or training",
        sample_sha256=digest(folder/"verified_sample.json"), relevance="shared MTG-Jamendo genre tags",
        seeds=plan["seeds"],results=results),indent=2,allow_nan=False))


if __name__ == "__main__":
    main(Path(sys.argv[1]))
