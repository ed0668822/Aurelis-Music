"""Train independent multilabel musical context heads over a frozen FMA/CED feature set."""
import json
from pathlib import Path
import sys
import time

import numpy as np
import torch
from torch import nn
from torch.nn import functional as F

from ranking import Ranker, data, input_hash


def average_precision(labels,scores):
    order = np.argsort(-scores,axis=0,kind="stable")
    y = np.take_along_axis(labels,order,axis=0)
    ranked = np.take_along_axis(scores,order,axis=0)
    # Accumulate right at each equal-score group boundary.
    boundary = np.vstack((ranked[:-1]!=ranked[1:],np.ones((1,ranked.shape[1]),dtype=bool)))
    cumulative = np.cumsum(y,axis=0)
    observed = np.where(boundary,cumulative,0)
    prev = np.maximum.accumulate(observed,axis=0)
    increment = observed - np.vstack((np.zeros_like(prev[:1]),prev[:-1]))
    counts = y.sum(0)
    return np.divide((np.maximum(increment,0)*cumulative/np.arange(1,len(y)+1)[:,None]).sum(0),counts,
                     where=counts>0,out=np.full(counts.shape,np.nan,dtype=float))


def measure(labels,scores,references,artists):
    keep = (labels.sum(0)>=3) & ((1-labels).sum(0)>=3)
    if keep.sum()<8:
        return dict(qualified=False, reason="Insufficient evaluation labels",labels=int(keep.sum()))
    y = labels[:,keep]
    x = scores[:,keep]
    base = [z[:,keep] for z in references]
    def metric(y,z):
        return float(np.nanmean(average_precision(y,z)))
    estimates = [metric(y,b) for b in base]
    map_ = metric(y,x)
    groups = [np.flatnonzero(artists==artist) for artist in np.unique(artists)]
    draws = np.random.default_rng(2604).integers(0,len(groups),size=(2000,len(groups)))
    paired = []
    for draw in draws:
        batch = np.concatenate([groups[i] for i in draw])
        paired.append(metric(y[batch],x[batch])-max(metric(y[batch],b[batch]) for b in base))
    return dict(map=map_,centroid_map=estimates[0],balanced_tag_map=estimates[1],
                delta=map_-max(estimates),lower95=float(np.quantile(paired,.025)),
                upper95=float(np.quantile(paired,.975)), labels=int(keep.sum()),
                min_positive_tracks=int(y.sum(0).min()), artists=len(groups),tracks=len(y))


class Context(nn.Sequential):
    def __init__(self, count):
        super().__init__(nn.Linear(256,128),nn.GELU(),nn.Dropout(.1),nn.Linear(128,count))

    def forward(self,x):
        return super().forward(F.normalize(x,dim=1))


def run(spec):
    started = time.monotonic()
    torch.set_num_threads(1)
    vectors, full_labels, artists, split, tags = data(spec)
    train,val = split["train"],split["validation"]
    saved = torch.load(input_hash("checkpoint.pt",spec["reference_sha"]),
                       map_location="cpu",weights_only=True)
    reference_tags = saved["tags"]
    reference_data_sha = spec.get("reference_data_sha",spec["data_sha"])
    if (saved["generation"]["data_sha"] != reference_data_sha
        or (reference_data_sha == spec["data_sha"] and reference_tags != tags)):
        raise ValueError("Balanced reference differs from its frozen training corpus")
    reference_columns = {tag:i for i,tag in enumerate(reference_tags)}
    eligible = (full_labels[train].sum(0)>=5)&((1-full_labels[train]).sum(0)>=5)
    eligible &= np.asarray([tag in reference_columns for tag in tags])
    used_tags = [tag for tag,keep in zip(tags,eligible,strict=True) if keep]
    if len(used_tags)<8:
        raise ValueError("Insufficient licensed genre labels on training side")
    x = torch.tensor(vectors)
    normalized = F.normalize(x,dim=1)
    y = torch.tensor(full_labels[:,eligible])
    pos = y[train].sum(0)
    centroids = F.normalize(y[train].T @ normalized[train],dim=1)
    graded = Ranker(len(reference_tags),saved["generation"]["method"],saved["generation"].get("width")).eval()
    graded.load_state_dict(saved["best"]["state"])
    reference_indices = [reference_columns[tag] for tag in used_tags]

    def references(indices):
        with torch.inference_mode():
            logits,_ = graded(x[indices])
            return [(normalized[indices] @ centroids.T).numpy(),logits[:,reference_indices].numpy()]
    val_references = references(val)
    records, models = [], []
    for seed in spec["seeds"]:
        torch.manual_seed(seed)
        model = Context(len(used_tags))
        optimizer = torch.optim.AdamW(model.parameters(),lr=3e-4)
        scheduler = torch.optim.lr_scheduler.ReduceLROnPlateau(optimizer,mode="max",patience=5,factor=.5)
        weight = ((len(train)-pos)/pos).clamp(1,10)
        best, best_epoch, best_weights = -1.,0,None
        rng = torch.Generator().manual_seed(seed)
        val_label = y[val].numpy()
        mask = (val_label.sum(0)>=3)&((1-val_label).sum(0)>=3)
        if mask.sum()<8:
            raise ValueError("Insufficient independent validation labels")
        for epoch in range(1,151):
            model.train()
            loss_sum = 0.
            for chunk in torch.randperm(len(train),generator=rng).split(32):
                batch = train[chunk.numpy()]
                optimizer.zero_grad()
                loss = F.binary_cross_entropy_with_logits(model(x[batch]),y[batch],pos_weight=weight)
                if not torch.isfinite(loss):
                    raise ValueError("Context training loss is non-finite")
                loss.backward()
                nn.utils.clip_grad_norm_(model.parameters(),1.)
                optimizer.step()
                loss_sum += loss.item()*len(batch)
            model.eval()
            with torch.inference_mode():
                p = model(x[val]).numpy()
            score = float(np.nanmean(average_precision(val_label[:,mask],p[:,mask])))
            if score>=best+.001:
                best,best_epoch,best_weights = score,epoch,{k:v.detach().clone() for k,v in model.state_dict().items()}
            scheduler.step(score)
            if epoch-best_epoch>=12 or time.monotonic()-started > spec.get("work_seconds",600):
                break
        torch.save(dict(model=model.state_dict(),best=best_weights,optimizer=optimizer.state_dict(),
                        scheduler=scheduler.state_dict(),epoch=epoch,seed=seed,data_sha=spec["data_sha"],
                        tags=used_tags,rng=torch.get_rng_state(),sampling_rng=rng.get_state()),
                   f"checkpoint-{seed}.pt")
        model.load_state_dict(best_weights)
        models.append(model)
        with torch.inference_mode():
            metrics=measure(val_label,model(x[val]).numpy(),val_references,artists[val])
        records.append(dict(metrics,seed=seed,epoch=epoch,best_epoch=best_epoch,train_loss=loss_sum/len(train)))
    rank = max(range(len(records)),key=lambda k:records[k]["map"])
    qualified = min(row["lower95"] for row in records)>0 and np.mean([row["delta"] for row in records])>=.01
    report = dict(task="genre_multilabel",parameters=sum(p.numel() for p in models[rank].parameters()),
                  tracks=len(x), eligible_tags=len(used_tags),passed=False,
                  selected_seed=spec["seeds"][rank],validation=records,torch_version=torch.__version__)
    if qualified:
        test = split["test"]
        test_refs = references(test)
        with torch.inference_mode():
            evaluated = [measure(y[test].numpy(),model(x[test]).numpy(),test_refs,artists[test]) for model in models]
        report["test"] = evaluated
        if min(row.get("lower95",-1.) for row in evaluated)>0 and np.mean([row["delta"] for row in evaluated])>=.01:
            import onnx
            import onnxruntime as ort
            model = models[rank]
            model.eval()
            example = x[test][:1]
            torch.onnx.export(model,example,"candidate.onnx",input_names=["ced_embedding"],output_names=["tag_logits"],
                              opset_version=17,dynamo=False)
            onnx.checker.check_model("candidate.onnx",full_check=True)
            options=ort.SessionOptions()
            options.intra_op_num_threads=options.inter_op_num_threads=1
            runtime=ort.InferenceSession("candidate.onnx",options,providers=["CPUExecutionProvider"])
            latencies = []
            with torch.inference_mode():
                for sample in x[test].split(1):
                    begin=time.perf_counter()
                    output,=runtime.run(None,{"ced_embedding":sample.numpy()})
                    latencies.append((time.perf_counter()-begin)*1000)
                    np.testing.assert_allclose(output,model(sample).numpy(),atol=1e-4,rtol=1e-4)
            report.update(passed=True,cpu_ms_p95=float(np.quantile(latencies,.95)))
            Path("context_labels.json").write_text(json.dumps({"tags":used_tags,"device":"cpu","dtype":"float32"}))
    report["seconds"]=time.monotonic()-started
    Path("campaign_result.json").write_text(json.dumps(report,allow_nan=False))
    print(json.dumps(report,allow_nan=False))


if __name__=="__main__":
    run(json.loads(Path(sys.argv[1]).read_text()))
