"""Train and independently qualify the Aurelis Intelligence ranking encoder."""
import hashlib
import json
import os
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
import torch
from torch import nn
from torch.nn import functional as F

METHODS = ("control", "residual", "contrastive", "balanced", "wider")


class Ranker(nn.Module):
    def __init__(self, classes, method, width=None):
        super().__init__()
        self.residual = method != "control"
        hidden = width or (512 if method == "wider" else 256)
        dimensions = 256 if self.residual else 128
        self.project = nn.Sequential(nn.Linear(256,hidden), nn.GELU(), nn.Dropout(.1),
                                     nn.Linear(hidden,dimensions))
        self.classifier = nn.Linear(dimensions, classes)

    def forward(self, x):
        z = self.project(x)
        if self.residual:
            z = F.normalize(x, dim=-1) + .1*z
        z = F.normalize(z, dim=-1)
        return self.classifier(z), z


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream,"sha256").hexdigest()


def input_files(name):
    return list(Path("/kaggle/input").rglob(name))


def input_hash(name, sha256):
    choices = input_files(name)
    if name == 'checkpoint.pt':
        choices += input_files('checkpoint-*.pt')
    matches = [file for file in choices if digest(file) == sha256]
    if len(matches) != 1:
        raise ValueError(f"Expected one verified {name} input")
    return matches[0]


def data(spec):
    feature_path = input_hash("features.npz", spec["data_sha"])
    manifest = feature_path.with_name("data_manifest.json")
    rows = json.loads(manifest.read_text())
    split = json.loads(feature_path.with_name("partitions.json").read_text())
    archive = np.load(feature_path, allow_pickle=False)
    if (str(archive["manifest_sha"]) != digest(manifest)
        or archive["ids"].tolist() != [row["id"] for row in rows]):
        raise ValueError("Manifest differs from features")
    groups = {part: np.array([i for i,row in enumerate(rows) if split[str(row["id"])] == part])
              for part in ("train", "validation", "test")}
    tags = sorted({tag for i in groups["train"] for tag in rows[i]["tags"]})
    if not tags or min(map(len,groups.values())) < 10:
        raise ValueError("No viable held-out data")
    labels = np.asarray([[tag in row["tags"] for tag in tags] for row in rows], dtype=np.float32)
    return archive["vectors"].mean(axis=1), labels, np.array([row["artist_id"] for row in rows]), groups, tags


def quality(vectors, labels, artists):
    scores = vectors @ vectors.T
    ranking = []
    for i in range(len(vectors)):
        choices = np.flatnonzero(artists != artists[i])
        relevant = (labels[choices] @ labels[i]) > 0
        if not relevant.any():
            continue
        hits = relevant[np.argsort(-scores[i,choices],kind="stable")[:10]]
        discount = 1 / np.log2(np.arange(2,len(hits)+2))
        ranking.append((int(artists[i]), float((hits @ discount) / discount[:relevant.sum()].sum()),
                        float(hits.sum()/relevant.sum())))
    if len({row[0] for row in ranking}) < 5:
        raise ValueError("Insufficient independent retrieval queries")
    return np.asarray(ranking)


def compare(predictions, source, labels, artists):
    # Evaluate each explicitly named argument. Do not close over an ambient
    # vectors variable: the notebook and standalone worker share this function.
    candidate = quality(predictions, labels, artists)
    baseline = quality(source, labels, artists)
    delta = candidate[:,1] - baseline[:,1]
    groups = np.unique(candidate[:,0])
    # Cluster bootstrap preserves dependence between queries by the same artist.
    cluster_values = np.array([delta[candidate[:,0] == g].sum() for g in groups])
    cluster_sizes = np.array([(candidate[:,0] == g).sum() for g in groups])
    sampled = np.random.default_rng(802).integers(0,len(groups),size=(2000,len(groups)))
    boot = cluster_values[sampled].sum(1)/cluster_sizes[sampled].sum(1)
    return dict(ndcg10=float(candidate[:,1].mean()), baseline_ndcg10=float(baseline[:,1].mean()),
                recall10=float(candidate[:,2].mean()), baseline_recall10=float(baseline[:,2].mean()),
                delta_ndcg10=float(delta.mean()),
                delta_recall10=float((candidate[:,2]-baseline[:,2]).mean()),
                lower95=float(np.quantile(boot,.025)), upper95=float(np.quantile(boot,.975)),
                queries=len(candidate), artists=len(groups), fold_tracks=len(predictions))


def losses(logits, z, labels, artists, method):
    classification = F.binary_cross_entropy_with_logits(logits, labels)
    same_artist = artists[:,None] == artists[None,:]
    matches = (labels @ labels.T) > 0
    positive = matches & ~same_artist
    negative = ~matches & ~same_artist
    usable = positive.any(1) & negative.any(1)
    if not usable.any():
        return classification
    scores = (z @ z.T)[usable]
    same, different = positive[usable], negative[usable]
    if METHODS.index(method) < 2:
        closest_negative = scores.masked_fill(~different,-2).amax(1)
        farthest_positive = scores.masked_fill(~same,2).amin(1)
        return classification + F.relu(.1 + closest_negative - farthest_positive).mean()
    log_probs = F.log_softmax((scores / .1).masked_fill(~(same | different),-1e4),dim=1)
    return classification - ((log_probs * same).sum(1)/same.sum(1)).mean()


def warm_start(model, tags, seed, sha256):
    checkpoint = torch.load(input_hash("checkpoint.pt",sha256),map_location="cpu",weights_only=True)
    if checkpoint["generation"]["seed"] != seed or checkpoint["generation"]["method"] not in {"balanced","wider"}:
        raise ValueError("Warm start must use a qualifying same-seed model")
    generation = checkpoint["generation"]
    parent = Ranker(len(checkpoint["tags"]),generation["method"],generation.get("width"))
    parent.load_state_dict(checkpoint["best"]["state"])
    width = parent.project[0].out_features
    with torch.no_grad():
        if width > model.project[0].out_features:
            raise ValueError("Warm start target is narrower than its parent")
        model.project[0].weight[:width].copy_(parent.project[0].weight)
        model.project[0].bias[:width].copy_(parent.project[0].bias)
        model.project[-1].weight.zero_()
        model.project[-1].weight[:,:width].copy_(parent.project[-1].weight)
        model.project[-1].bias.copy_(parent.project[-1].bias)
        previous = {tag:i for i,tag in enumerate(checkpoint["tags"])}
        for i,tag in enumerate(tags):
            if tag in previous:
                model.classifier.weight[i].copy_(parent.classifier.weight[previous[tag]])
                model.classifier.bias[i].copy_(parent.classifier.bias[previous[tag]])


def trial(spec):
    device = torch.device(spec.get("device", "cuda"))
    cuda = device.type == "cuda"
    if cuda and not torch.cuda.is_available():
        raise RuntimeError("A verified free CUDA worker is required")
    torch.set_num_threads(1)
    torch.manual_seed(spec["seed"])
    torch.backends.cuda.matmul.allow_tf32 = False
    torch.backends.cudnn.allow_tf32 = False
    vectors, labels, artists, groups, tags = data(spec)
    train_idx, val_idx = groups["train"], groups["validation"]
    method = spec["method"]
    x, y = torch.from_numpy(vectors).to(device), torch.from_numpy(labels).to(device)
    who = torch.from_numpy(artists).to(device)
    model = Ranker(len(tags), method, spec.get("width")).to(device)
    optimizer = torch.optim.AdamW(model.parameters(),lr=.0003)
    scheduler = torch.optim.lr_scheduler.ReduceLROnPlateau(optimizer,mode="max",patience=4,factor=.5)
    generation = {k:spec[k] for k in ("method","seed","data_sha")}
    if spec.get("width") is not None:
        generation["width"] = spec["width"]
    best, best_epoch, start, history = None, 0, 0, []
    parent_vectors = None
    if spec.get("warm_sha"):
        warm_start(model, tags, spec["seed"], spec["warm_sha"])
        model.eval()
        with torch.inference_mode():
            parent_vectors = model(x[val_idx])[1].detach().cpu()
    if spec["checkpoint_sha"]:
        checkpoint = torch.load(input_hash("checkpoint.pt",spec["checkpoint_sha"]),
                                map_location="cpu",weights_only=True)
        if checkpoint["generation"] != generation or checkpoint["tags"] != tags:
            raise ValueError("Checkpoint data or experiment differs")
        model.load_state_dict(checkpoint["model"])
        optimizer.load_state_dict(checkpoint["optimizer"])
        scheduler.load_state_dict(checkpoint["scheduler"])
        torch.set_rng_state(checkpoint["rng"])
        if cuda and checkpoint.get("cuda_rng") is not None:
            torch.cuda.set_rng_state(checkpoint["cuda_rng"])
        best, best_epoch, start, history = (checkpoint[k] for k in ("best","best_epoch","epoch","history"))
        parent_vectors = checkpoint.get("parent_vectors")
    val_source = F.normalize(x[val_idx],dim=1).cpu().numpy()
    train_idx = torch.tensor(train_idx)
    distribution = y[train_idx].cpu()
    weights = (distribution / distribution.sum(0).clamp_min(1)).sum(1).clamp_min(.0001)
    began = time.monotonic()
    epoch = start
    for epoch in range(start + 1, spec["epochs"] + 1):
        model.train()
        order = (torch.multinomial(weights,len(train_idx),replacement=True) if METHODS.index(method) >= 3
                 else torch.randperm(len(train_idx)))
        total = 0.
        for batch in train_idx[order].split(32):
            optimizer.zero_grad()
            logits, representation = model(x[batch])
            loss = losses(logits,representation,y[batch],who[batch],method)
            if not torch.isfinite(loss):
                raise ValueError("Non-finite training loss")
            loss.backward()
            nn.utils.clip_grad_norm_(model.parameters(),1.)
            optimizer.step()
            total += loss.item()*len(batch)
        model.eval()
        with torch.inference_mode():
            logits, z = model(x[val_idx])
            result = compare(z.cpu().numpy(),val_source,labels[val_idx],artists[val_idx])
            result.update(train_loss=total/len(train_idx),
                          val_loss=F.binary_cross_entropy_with_logits(logits,y[val_idx]).item())
        history.append(dict(result,epoch=epoch))
        if best is None or result["ndcg10"] >= best["metrics"]["ndcg10"] + .001:
            best = dict(metrics=result, state={k:v.detach().cpu().clone() for k,v in model.state_dict().items()})
            best_epoch = epoch
        scheduler.step(result["ndcg10"])
        torch.save(dict(generation=generation, tags=tags, epoch=epoch, best_epoch=best_epoch, best=best,
                        model=model.state_dict(), optimizer=optimizer.state_dict(), scheduler=scheduler.state_dict(),
                        rng=torch.get_rng_state(), cuda_rng=torch.cuda.get_rng_state() if cuda else None,
                        device=device.type, history=history, parent_vectors=parent_vectors), "checkpoint.tmp")
        os.replace("checkpoint.tmp","checkpoint.pt")
        if epoch - best_epoch >= 12 or time.monotonic()-began > spec.get("work_seconds", 1400):
            break
    if epoch == start:
        raise ValueError("No optimizer steps taken")
    compared = {}
    if spec.get("width") is not None:
        if parent_vectors is None:
            raise ValueError("Capacity trial lacks its fixed validation comparison")
        model.load_state_dict(best["state"])
        model.eval()
        with torch.inference_mode():
            _, candidate = model(x[val_idx])
        comparison = compare(candidate.cpu().numpy(),parent_vectors.numpy(),labels[val_idx],artists[val_idx])
        compared = dict(parent_delta_ndcg10=comparison["delta_ndcg10"],
                        parent_delta_recall10=comparison["delta_recall10"], parent_lower95=comparison["lower95"])
    Path("campaign_result.json").write_text(json.dumps(dict(
        best["metrics"], **compared, epoch=epoch, best_epoch=best_epoch,
        converged=epoch-best_epoch>=12, parameters=sum(p.numel() for p in model.parameters()),
        tracks=len(vectors), samples={k:len(v) for k,v in groups.items()}, seed=spec["seed"],
        device=device.type, resume_device=checkpoint.get("device", "cuda") if spec["checkpoint_sha"] else None,
        peak_allocated_bytes=torch.cuda.max_memory_allocated() if cuda else None,
        seconds=time.monotonic()-began, torch_version=torch.__version__, cuda=torch.version.cuda,
        devices=[torch.cuda.get_device_name(i) for i in range(torch.cuda.device_count())] if cuda else [])))


def validate_frozen_candidates(spec, vectors, labels, artists, groups, tags):
    if not spec.get("comparison_checkpoints"):
        return {}
    fold = groups["validation"]
    inputs = torch.from_numpy(vectors[fold])
    baseline = F.normalize(inputs,dim=1).numpy()
    scores = {}
    for method, names in (("balanced",spec["checkpoint_hashes"]),("wider",spec["comparison_checkpoints"])):
        rows = []
        for sha256 in names:
            checkpoint = torch.load(input_hash("checkpoint.pt",sha256),map_location="cpu",weights_only=True)
            if (checkpoint["generation"]["method"] != method or checkpoint["generation"]["data_sha"] != spec["data_sha"]
                or checkpoint["tags"] != tags):
                raise ValueError("Validation checkpoint provenance differs")
            model = Ranker(len(tags),method).eval()
            model.load_state_dict(checkpoint["best"]["state"])
            with torch.inference_mode():
                _, output = model(inputs)
            result = compare(output.numpy(),baseline,labels[fold],artists[fold])
            expected = checkpoint["best"]["metrics"]["ndcg10"]
            if abs(result["ndcg10"]-expected) > .002:
                raise ValueError("Validation result differs from the frozen checkpoint metrics")
            rows.append(result["ndcg10"])
        scores[method] = float(np.mean(rows))
    return scores


def final(spec):
    def check_deadline():
        if spec.get("deadline") and datetime.now(timezone.utc) >= datetime.fromisoformat(spec["deadline"]):
            raise TimeoutError("Frozen evaluation deadline reached")

    check_deadline()
    import onnx
    import onnxruntime as ort

    vectors, labels, artists, groups, tags = data(spec)
    reference = validate_frozen_candidates(spec, vectors, labels, artists, groups, tags)
    test = groups["test"]
    x = torch.from_numpy(vectors[test])
    baseline = F.normalize(x,dim=1).numpy()
    results, parent_results = [], []
    selected_model, best_val = None, -1.
    parent_hashes = spec.get("parent_checkpoints",[None]*len(spec["checkpoint_hashes"]))
    for sha256,parent_sha in zip(spec["checkpoint_hashes"],parent_hashes,strict=True):
        checkpoint = torch.load(input_hash("checkpoint.pt",sha256),map_location="cpu",weights_only=True)
        if checkpoint["generation"]["data_sha"] != spec["data_sha"] or checkpoint["tags"] != tags:
            raise ValueError("Final checkpoint belongs to another feature corpus")
        candidate = Ranker(len(tags),checkpoint["generation"]["method"],checkpoint["generation"].get("width"))
        candidate.load_state_dict(checkpoint["best"]["state"])
        candidate.eval()
        with torch.no_grad():
            _, z = candidate(x)
        results.append(compare(z.numpy(),baseline,labels[test],artists[test]))
        if parent_sha:
            parent = torch.load(input_hash("checkpoint.pt",parent_sha),map_location="cpu",weights_only=True)
            generation = parent["generation"]
            if generation["seed"] != checkpoint["generation"]["seed"] or generation["method"] != "balanced":
                raise ValueError("Independent capacity comparison must use the frozen parent seed")
            reference_model = Ranker(len(parent["tags"]),generation["method"],generation.get("width")).eval()
            reference_model.load_state_dict(parent["best"]["state"])
            with torch.inference_mode():
                _, reference_vectors = reference_model(x)
            parent_results.append(compare(z.numpy(),reference_vectors.numpy(),labels[test],artists[test]))
        val_score = checkpoint["best"]["metrics"]["ndcg10"]
        if val_score > best_val:
            selected_model,best_val = candidate,val_score
    report = {key:float(np.mean([row[key] for row in results])) for key in results[0]}
    report["passed"] = (min(row["lower95"] for row in results)>0 and report["delta_ndcg10"]>=.01
                        and report["delta_recall10"]>=-.01)
    if parent_results:
        parent_delta = float(np.mean([row["delta_ndcg10"] for row in parent_results]))
        parent_recall_delta = float(np.mean([row["delta_recall10"] for row in parent_results]))
        report["parent_comparison"] = dict(seeds=parent_results,delta_ndcg10=parent_delta,
                                           delta_recall10=parent_recall_delta)
        report["passed"] = (report["passed"] and min(row["lower95"] for row in parent_results)>0
                            and parent_delta>=.005 and parent_recall_delta>=-.01)
    report.update(frozen_validation=reference,seeds=results, tracks=len(vectors),parameters=sum(p.numel() for p in selected_model.parameters()))
    if report["passed"]:
        check_deadline()
        torch.onnx.export(selected_model,x[:1],"candidate.onnx",opset_version=17,dynamo=False,
                          input_names=["ced_embedding"],output_names=["tag_logits","vector"])
        graph = onnx.load("candidate.onnx",load_external_data=False)
        onnx.checker.check_model(graph,full_check=True)
        if any(t.data_location == onnx.TensorProto.EXTERNAL for t in graph.graph.initializer):
            raise ValueError("Export refers to external weights")
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = opts.inter_op_num_threads = 1
        session = ort.InferenceSession("candidate.onnx",opts,providers=["CPUExecutionProvider"])
        elapsed = []
        with torch.no_grad():
            for sample in x.split(1):
                began = time.perf_counter()
                result = session.run(None,{"ced_embedding":sample.numpy()})
                elapsed.append((time.perf_counter()-began)*1000)
                for reference, observed in zip(selected_model(sample),result,strict=True):
                    np.testing.assert_allclose(reference.numpy(),observed,atol=1e-4,rtol=1e-4)
        report["cpu_ms_p50"] = float(np.median(elapsed))
        report["cpu_ms_p95"] = float(np.quantile(elapsed,.95))
    check_deadline()
    Path("campaign_result.json").write_text(json.dumps(report))


if __name__ == "__main__":
    specification = json.loads(Path(sys.argv[1]).read_text())
    if specification["kind"] == "trial":
        trial(specification)
    else:
        final(specification)
