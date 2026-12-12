"""One bounded FP32 CPU experiment with an epoch-zero frozen-parent control."""
import json
from pathlib import Path
import sys
from datetime import datetime, timezone

import numpy as np
import torch
from torch.nn import functional as F
from ranking import Ranker, compare, data, input_hash, losses, quality, warm_start


def paired(candidate, baseline, labels, artists):
    report = compare(candidate, baseline, labels, artists)
    a, b = quality(candidate, labels, artists), quality(baseline, labels, artists)
    if not np.array_equal(a[:, 0], b[:, 0]):
        raise ValueError("Unpaired retrieval queries")
    groups = np.unique(a[:, 0])
    delta = a[:, 2] - b[:, 2]
    totals = np.array([delta[a[:, 0] == g].sum() for g in groups])
    sizes = np.array([(a[:, 0] == g).sum() for g in groups])
    sample = np.random.default_rng(802).integers(0, len(groups), size=(2000, len(groups)))
    boot = totals[sample].sum(1) / sizes[sample].sum(1)
    report.update(recall_lower95=float(np.quantile(boot, .025)),
                  recall_upper95=float(np.quantile(boot, .975)))
    return report


def anchored_loss(logits, embedding, labels, artists, reference, hard_negatives=None):
    # Optimize retrieval directly across artists, with graded tag similarity
    # and a frozen-parent anchor to preserve the already useful geometry.
    overlap = labels @ labels.T
    union = labels.sum(1)[:, None] + labels.sum(1)[None, :] - overlap
    relevance = overlap / union.clamp_min(1)
    cross = artists[:, None] != artists[None, :]
    positive = (relevance > 0) & cross
    usable = positive.any(1) & (cross & ~positive).any(1)
    loss = .25 * F.binary_cross_entropy_with_logits(logits, labels)
    if usable.any():
        targets = (relevance * positive)[usable]
        targets = targets / targets.sum(1, keepdim=True)
        scores = (embedding @ embedding.T / .1)[usable]
        allowed = cross[usable]
        if hard_negatives is not None:
            negatives = allowed & ~positive[usable]
            indices = scores.detach().masked_fill(~negatives, float('-inf')).topk(min(hard_negatives, scores.shape[1]), dim=1).indices
            hard = torch.zeros_like(negatives).scatter_(1, indices, True) & negatives
            allowed = positive[usable] | hard
        log_probs = F.log_softmax(scores.masked_fill(~allowed, -1e4), dim=1)
        loss = loss - (targets * log_probs).sum(1).mean()
    return loss + 2. * (1. - F.cosine_similarity(embedding, reference).mean())


def deadline_check(spec):
    if spec.get("deadline") and datetime.now(timezone.utc) >= datetime.fromisoformat(spec["deadline"]):
        raise TimeoutError("Intensive training deadline reached")


def run_seed(spec, trial, dataset):
    vectors, labels, artists, groups, tags = dataset
    if len(vectors) != spec["target"]:
        raise ValueError("Refinement corpus mismatch")
    seed = trial["seed"]
    torch.manual_seed(seed)
    parent = torch.load(input_hash("checkpoint.pt", trial["warm_sha"]),
                        map_location="cpu", weights_only=True)
    generation = parent["generation"]
    finalization = spec.get("finalization") is True
    if finalization and (generation.get("data_sha") != spec["data_sha"] or parent["tags"] != tags):
        raise ValueError("Intensive checkpoint corpus or tags differ")
    if generation["seed"] != seed or generation["method"] != "balanced":
        raise ValueError("Refinement parent mismatch")
    warm = Ranker(len(parent["tags"]), "balanced", generation.get("width")).eval()
    warm.load_state_dict(parent["best"]["state"])
    approved_sha = trial.get("approved_sha", trial["warm_sha"])
    approved = torch.load(input_hash("checkpoint.pt", approved_sha), map_location="cpu", weights_only=True)
    approved_gen = approved["generation"]
    if approved_gen["seed"] != seed or approved_gen["method"] != "balanced":
        raise ValueError("Approved checkpoint identity mismatch")
    frozen = Ranker(len(approved["tags"]), "balanced", approved_gen.get("width")).eval()
    frozen.load_state_dict(approved["best"]["state"])
    model = Ranker(len(tags), "balanced", 256)
    warm_start(model, tags, seed, trial["warm_sha"])
    train, validation = groups["train"], groups["validation"]
    x, y, who = torch.from_numpy(vectors), torch.from_numpy(labels), torch.from_numpy(artists)
    vx, vy, va = x[validation], labels[validation], artists[validation]
    ced = F.normalize(vx, dim=1).numpy()
    model.eval()
    with torch.no_grad():
        original = frozen(vx)[1].numpy()
        start = warm(vx)[1].numpy()
        np.testing.assert_allclose(model(vx)[1].numpy(), start, atol=1e-6, rtol=1e-5)
    zero = paired(start, ced, vy, va)
    best = dict(metrics=zero, state={k: v.detach().clone() for k, v in model.state_dict().items()})
    best_epoch = 0
    history = [dict(zero, epoch=0)]
    def selection_score(vectors):
        p = paired(vectors, original, vy, va)
        return p["lower95"] if p["delta_recall10"] >= -spec["maximum_recall_loss"] else float("-inf")
    best_score = selection_score(start) if spec.get("continuation") else zero["ndcg10"]
    optimizer = torch.optim.AdamW(model.parameters(), lr=spec["learning_rate"])
    scheduler = torch.optim.lr_scheduler.ReduceLROnPlateau(optimizer, mode="max", patience=4, factor=.5)
    train = torch.as_tensor(train)
    distribution = y[train]
    weights = (distribution / distribution.sum(0).clamp_min(1)).sum(1).clamp_min(.0001)
    steps = 0
    if finalization:
        _, inverse, counts = torch.unique(who[train], return_inverse=True, return_counts=True)
        weights = counts[inverse].float().reciprocal()
    intensive = spec.get("strategy") == "anchored-contrastive"
    for epoch in range(1, spec["epochs"] + 1):
        deadline_check(spec)
        model.train()
        order = (torch.randperm(len(train)) if intensive and not finalization else
                 torch.multinomial(weights, len(train), replacement=True))
        for batch in train[order].split(128 if intensive else 32):
            deadline_check(spec)
            optimizer.zero_grad()
            logits, embedding = model(x[batch])
            if intensive:
                with torch.no_grad():
                    reference = frozen(x[batch])[1]
                loss = anchored_loss(logits, embedding, y[batch], who[batch], reference, 16 if finalization else None)
            else:
                loss = losses(logits, embedding, y[batch], who[batch], "balanced")
            if not torch.isfinite(loss):
                raise ValueError("Non-finite refinement loss")
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1., error_if_nonfinite=True)
            optimizer.step()
            steps += 1
            if finalization and steps == 1:
                print(f'OPTIMIZER_STEP seed={seed} step={steps} loss={loss.item():.8f}', flush=True)
        model.eval()
        with torch.no_grad():
            candidate = model(vx)[1].numpy()
        current = paired(candidate, ced, vy, va)
        history.append(dict(current, epoch=epoch))
        score = selection_score(candidate) if spec.get("continuation") else current["ndcg10"]
        if np.isfinite(score) and score >= best_score + .001 and (not spec.get("continuation") or current["ndcg10"] >= zero["ndcg10"] - .001):
            best = dict(metrics=current, state={k: v.detach().clone() for k, v in model.state_dict().items()})
            best_epoch, best_score = epoch, score
        scheduler.step(current["ndcg10"])
        if finalization:
            print(f'EPOCH seed={seed} epoch={epoch} optimizer_steps={steps} ndcg10={current["ndcg10"]:.8f}', flush=True)
            if epoch - best_epoch >= 4:
                break
    model.load_state_dict(best["state"])
    model.eval()
    with torch.no_grad():
        candidate = model(vx)[1].numpy()
    against_parent = paired(candidate, original, vy, va)
    against_ced = paired(candidate, ced, vy, va)
    checkpoint = f"checkpoint-{seed}.pt"
    torch.save(dict(generation=dict(method="balanced", seed=seed, width=256, data_sha=spec["data_sha"]),
                    tags=tags, best=best, epoch=epoch, best_epoch=best_epoch,
                    parent_sha=trial["warm_sha"], history=history), checkpoint)
    return dict(seed=seed, parent_sha=trial["warm_sha"], approved_sha=approved_sha, epoch=epoch, best_epoch=best_epoch,
                parameters=sum(p.numel() for p in model.parameters()), optimizer_steps=steps,
                epoch_zero_vs_ced=zero, candidate_vs_ced=against_ced, candidate_vs_parent=against_parent,
                history=history)


def main(spec):
    intensive = spec.get("strategy") == "anchored-contrastive"
    continuation = spec.get("continuation") is True
    finalization = spec.get("finalization") is True
    expected = (.00003, 12) if finalization else ((.00005, 24) if continuation and intensive else ((.0001, 48) if intensive else (.00003, 12)))
    if finalization and (not continuation or not intensive):
        raise ValueError("Finalization requires verified intensive checkpoints")
    if continuation and (not intensive or any(not t.get("approved_sha") for t in spec["trials"])):
        raise ValueError("Continuation requires frozen approved references")
    if spec["device"] != "cpu" or (spec["learning_rate"], spec["epochs"]) != expected:
        raise ValueError("Unexpected refinement budget")
    if intensive and not spec.get("deadline"):
        raise ValueError("Intensive campaign requires an absolute deadline")
    deadline_check(spec)
    torch.set_num_threads(4 if intensive else 1)
    torch.set_num_interop_threads(1)
    torch.set_default_dtype(torch.float32)
    dataset = data(spec)
    results = [run_seed(spec, trial, dataset) for trial in spec["trials"]]
    Path("campaign_result.json").write_text(json.dumps(dict(device="cpu", tracks=spec["target"],
        validation_tracks=len(dataset[3]["validation"]), learning_rate=spec["learning_rate"],
        epochs=spec["epochs"], strategy=spec.get("strategy"), results=results), allow_nan=False))


if __name__ == "__main__":
    main(json.loads(Path(sys.argv[1]).read_text()))
