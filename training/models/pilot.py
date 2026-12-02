"""Context and metric-learning pilot. Run in the prepared directory on Kaggle GPU."""
import argparse
import hashlib
import json
import os
import random
import shutil
import time
from pathlib import Path

import numpy as np
import torch
from torch import nn
from torch.nn import functional as F

SEED = 2601


class Pilot(nn.Module):
    def __init__(self, classes):
        super().__init__()
        self.hidden = nn.Sequential(nn.Linear(256,256), nn.GELU(), nn.Dropout(.1))
        self.embedding = nn.Linear(256,128)
        self.classifier = nn.Linear(128,classes)

    def forward(self, x):
        z = F.normalize(self.embedding(self.hidden(x)), dim=-1)
        return self.classifier(z), z


def partition(rows, vectors):
    # Keep artists, identical recordings, matching titles and near-identical clips together.
    parent = list(range(len(rows)))

    def root(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    seen = {}
    for i, r in enumerate(rows):
        for key in [('artist',r['artist_id']),('sha',r['sha256']),('title',r['title'].casefold().strip())]:
            if key in seen:
                parent[root(i)] = root(seen[key])
            seen[key] = i
    flat = vectors.reshape(-1,256)
    for i,j in zip(*np.where(np.triu(flat @ flat.T > .995,1))):
        parent[root(i//2)] = root(j//2)
    groups = {}
    for i in range(len(rows)):
        groups.setdefault(root(i),[]).append(i)
    keys = sorted(groups)
    random.Random(SEED).shuffle(keys)
    result = [[],[],[]]
    for k in keys:
        target = 0 if len(result[0]) < .7*len(rows) else 1 if len(result[1]) < .15*len(rows) else 2
        result[target].extend(groups[k])
    if min(map(len,result)) < 3:
        raise ValueError("Insufficient independent data")
    return result


def metrics(z, labels, artists):
    scores = z @ z.T
    values = []
    recalls = []
    for i in range(len(z)):
        candidates = np.where(artists != artists[i])[0]
        relevant = (labels[candidates] @ labels[i]) > 0
        count = relevant.sum()
        if not count:
            continue
        hits = relevant[np.argsort(-scores[i,candidates],kind="stable")[:10]]
        discount = 1/np.log2(np.arange(len(hits))+2)
        values.append((hits @ discount)/discount[:min(10,count)].sum())
        recalls.append(hits.sum()/count)
    if not values:
        raise ValueError("No independent positive retrieval queries")
    return dict(ndcg10=float(np.mean(values)),recall10=float(np.mean(recalls)),queries=len(values))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--resume",type=Path)
    parser.add_argument("--epochs",type=int,default=3)
    args = parser.parse_args()
    if not torch.cuda.is_available():
        raise RuntimeError("Free CUDA device required for the pilot")
    torch.manual_seed(SEED)
    np.random.seed(SEED)
    random.seed(SEED)
    torch.backends.cuda.matmul.allow_tf32 = False
    manifest = Path("dataset_manifest.json").read_bytes()
    revision = hashlib.sha256(manifest).hexdigest()
    rows = json.loads(manifest)
    cache = np.load("features.npz")
    if str(cache["manifest_sha"]) != revision or cache["ids"].tolist() != [r["id"] for r in rows]:
        raise ValueError("Stale feature manifest")
    vectors = cache["vectors"]
    train,val,test = partition(rows,vectors)
    tags = sorted({tag for i in train for tag in rows[i]["tags"]})
    labels = np.array([[tag in r["tags"] for tag in tags] for r in rows],dtype="float32")
    artists = np.array([r["artist_id"] for r in rows])
    x = torch.tensor(vectors.mean(1),device="cuda")
    y = torch.tensor(labels,device="cuda")
    model = Pilot(len(tags)).cuda()
    opt = torch.optim.AdamW(model.parameters(),lr=.0003)
    scheduler = torch.optim.lr_scheduler.ExponentialLR(opt,.98)
    start = 0
    best = -1.
    best_state = None
    history = []
    if args.resume:
        c = torch.load(args.resume,map_location="cpu",weights_only=True)
        if c["manifest"] != revision or c["tags"] != tags or c["splits"] != [train,val,test]:
            raise ValueError("Incompatible checkpoint")
        model.load_state_dict(c["model"])
        opt.load_state_dict(c["optimizer"])
        scheduler.load_state_dict(c["scheduler"])
        torch.set_rng_state(c["rng"])
        torch.cuda.set_rng_state(c["cuda_rng"])
        start,best,best_state,history = c["epoch"],c["best"],c["best_state"],c["history"]
    info = dict(torch=torch.__version__,cuda=torch.version.cuda,devices=[dict(
        name=torch.cuda.get_device_name(i),vram_bytes=torch.cuda.get_device_properties(i).total_memory)
        for i in range(torch.cuda.device_count())],free_disk_bytes=shutil.disk_usage(".").free,
        parameters=sum(p.numel() for p in model.parameters()),samples=list(map(len,[train,val,test])))
    for epoch in range(start,min(30,args.epochs)):
        model.train()
        clock = time.monotonic()
        loss_sum = 0.
        for idx in torch.tensor(train)[torch.randperm(len(train))].split(32):
            logits,z = model(x[idx])
            loss = F.binary_cross_entropy_with_logits(logits,y[idx])
            similarity = z @ z.T
            related = (y[idx] @ y[idx].T) > 0
            same_artist = torch.tensor(artists[idx.tolist()],device="cuda")
            valid = same_artist[:,None] != same_artist[None,:]
            positives,negatives = related & valid, ~related & valid
            anchors = positives.any(1) & negatives.any(1)
            if anchors.any():
                positive = similarity.masked_fill(~positives,2.).amin(1)
                negative = similarity.masked_fill(~negatives,-2.).amax(1)
                loss = loss + F.relu(.1+negative[anchors]-positive[anchors]).mean()
            opt.zero_grad()
            loss.backward()
            nn.utils.clip_grad_norm_(model.parameters(),1.)
            opt.step()
            loss_sum += loss.item()*len(idx)
        torch.cuda.synchronize()
        seconds = time.monotonic()-clock
        model.eval()
        with torch.no_grad():
            logits,z = model(x[val])
            quality = metrics(z.cpu().numpy(),labels[val],artists[val])
            val_loss = F.binary_cross_entropy_with_logits(logits,y[val]).item()
        history.append(dict(epoch=epoch+1,train_loss=loss_sum/len(train),val_loss=val_loss,
                            tracks_per_second=len(train)/seconds,training_seconds=seconds,**quality))
        if quality["ndcg10"] > best:
            best = quality["ndcg10"]
            best_state = {k:t.detach().cpu().clone() for k,t in model.state_dict().items()}
        scheduler.step()
        torch.save(dict(manifest=revision,tags=tags,splits=[train,val,test],epoch=epoch+1,
                        model=model.state_dict(),optimizer=opt.state_dict(),scheduler=scheduler.state_dict(),
                        best=best,best_state=best_state,history=history,rng=torch.get_rng_state(),
                        cuda_rng=torch.cuda.get_rng_state()),"checkpoint.tmp")
        os.replace("checkpoint.tmp","checkpoint.pt")
    if best_state is None:
        raise ValueError("No trained checkpoint")
    model.load_state_dict(best_state)
    model.eval()
    with torch.no_grad():
        _,z = model(x[test])
        info["test"] = metrics(z.cpu().numpy(),labels[test],artists[test])
        baseline = F.normalize(x[test],dim=-1).cpu().numpy()
        info["baseline"] = metrics(baseline,labels[test],artists[test])
    info["validation_baseline"] = metrics(F.normalize(x[val], dim=-1).cpu().numpy(),labels[val],artists[val])
    info["best_validation_ndcg10"] = best
    info.update(history=history,peak_allocated_bytes=torch.cuda.max_memory_allocated())
    Path("metrics.json").write_text(json.dumps(info,indent=2))
    print(json.dumps(info))
    if best > info["validation_baseline"]["ndcg10"]:
        import onnxruntime as ort
        model = model.cpu()
        example = x[test][:1].cpu()
        torch.onnx.export(model,example,"pilot-candidate.onnx",opset_version=17,dynamo=False,
                          input_names=["ced_embedding"],output_names=["tag_logits","vector"])
        session = ort.InferenceSession("pilot-candidate.onnx",providers=["CPUExecutionProvider"])
        with torch.no_grad():
            for sample in x[test].cpu().split(1):
                for ref,out in zip(model(sample),session.run(None,{"ced_embedding":sample.numpy()})):
                    np.testing.assert_allclose(ref.numpy(),out,atol=1e-4,rtol=1e-4)


if __name__ == "__main__":
    main()
