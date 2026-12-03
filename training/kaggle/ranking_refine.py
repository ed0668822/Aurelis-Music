"""One bounded FP32 CPU experiment with an epoch-zero frozen-parent control."""
import json
from pathlib import Path
import sys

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


def run_seed(spec, trial, dataset):
    vectors, labels, artists, groups, tags = dataset
    if len(vectors) != spec["target"]:
        raise ValueError("Refinement corpus mismatch")
    seed = trial["seed"]
    torch.manual_seed(seed)
    parent = torch.load(input_hash("checkpoint.pt", trial["warm_sha"]),
                        map_location="cpu", weights_only=True)
    generation = parent["generation"]
    if generation["seed"] != seed or generation["method"] != "balanced":
        raise ValueError("Refinement parent mismatch")
    frozen = Ranker(len(parent["tags"]), "balanced", generation.get("width")).eval()
    frozen.load_state_dict(parent["best"]["state"])
    model = Ranker(len(tags), "balanced", 256)
    warm_start(model, tags, seed, trial["warm_sha"])
    train, validation = groups["train"], groups["validation"]
    x, y, who = torch.from_numpy(vectors), torch.from_numpy(labels), torch.from_numpy(artists)
    vx, vy, va = x[validation], labels[validation], artists[validation]
    ced = F.normalize(vx, dim=1).numpy()
    model.eval()
    with torch.no_grad():
        original = frozen(vx)[1].numpy()
        np.testing.assert_allclose(model(vx)[1].numpy(), original, atol=1e-6, rtol=1e-5)
    zero = paired(original, ced, vy, va)
    best = dict(metrics=zero, state={k: v.detach().clone() for k, v in model.state_dict().items()})
    best_epoch = 0
    history = [dict(zero, epoch=0)]
    optimizer = torch.optim.AdamW(model.parameters(), lr=spec["learning_rate"])
    scheduler = torch.optim.lr_scheduler.ReduceLROnPlateau(optimizer, mode="max", patience=4, factor=.5)
    train = torch.as_tensor(train)
    distribution = y[train]
    weights = (distribution / distribution.sum(0).clamp_min(1)).sum(1).clamp_min(.0001)
    steps = 0
    for epoch in range(1, spec["epochs"] + 1):
        model.train()
        order = torch.multinomial(weights, len(train), replacement=True)
        for batch in train[order].split(32):
            optimizer.zero_grad()
            logits, embedding = model(x[batch])
            loss = losses(logits, embedding, y[batch], who[batch], "balanced")
            if not torch.isfinite(loss):
                raise ValueError("Non-finite refinement loss")
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1., error_if_nonfinite=True)
            optimizer.step()
            steps += 1
        model.eval()
        with torch.no_grad():
            candidate = model(vx)[1].numpy()
        current = paired(candidate, ced, vy, va)
        history.append(dict(current, epoch=epoch))
        if current["ndcg10"] >= best["metrics"]["ndcg10"] + .001:
            best = dict(metrics=current, state={k: v.detach().clone() for k, v in model.state_dict().items()})
            best_epoch = epoch
        scheduler.step(current["ndcg10"])
    model.load_state_dict(best["state"])
    model.eval()
    with torch.no_grad():
        candidate = model(vx)[1].numpy()
    against_parent = paired(candidate, original, vy, va)
    against_ced = paired(candidate, ced, vy, va)
    checkpoint = f"checkpoint-{seed}.pt"
    torch.save(dict(generation=dict(method="balanced", seed=seed, width=256, data_sha=spec["data_sha"]),
                    tags=tags, best=best, epoch=spec["epochs"], best_epoch=best_epoch,
                    parent_sha=trial["warm_sha"], history=history), checkpoint)
    return dict(seed=seed, parent_sha=trial["warm_sha"], epoch=spec["epochs"], best_epoch=best_epoch,
                parameters=sum(p.numel() for p in model.parameters()), optimizer_steps=steps,
                epoch_zero_vs_ced=zero, candidate_vs_ced=against_ced, candidate_vs_parent=against_parent,
                history=history)


def main(spec):
    if spec["device"] != "cpu" or spec["learning_rate"] != .00003 or spec["epochs"] != 12:
        raise ValueError("Unexpected refinement budget")
    torch.set_num_threads(1)
    dataset = data(spec)
    results = [run_seed(spec, trial, dataset) for trial in spec["trials"]]
    Path("campaign_result.json").write_text(json.dumps(dict(device="cpu", tracks=spec["target"],
        validation_tracks=len(dataset[3]["validation"]), learning_rate=spec["learning_rate"],
        epochs=spec["epochs"], results=results), allow_nan=False))


if __name__ == "__main__":
    main(json.loads(Path(sys.argv[1]).read_text()))
