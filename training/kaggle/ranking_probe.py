"""Exercise real frozen inputs without optimizer steps or independent test metrics."""
import json
from pathlib import Path
import sys
import traceback

import torch
from torch.nn import functional as F

from ranking import Ranker, compare, data, losses, warm_start


def probe(trial):
    seed = trial["seed"]
    stage = "data"
    try:
        torch.manual_seed(seed)
        vectors, labels, artists, groups, tags = data(trial)
        if len(vectors) != trial["target"]:
            raise ValueError("Compact preflight corpus differs")
        stage = "warm_start"
        model = Ranker(len(tags), trial["method"], trial["width"])
        warm_start(model, tags, seed, trial["warm_sha"])
        stage = "validation_forward"
        x = torch.from_numpy(vectors)
        y = torch.from_numpy(labels)
        who = torch.from_numpy(artists)
        validation = groups["validation"]
        model.eval()
        with torch.inference_mode():
            _, embeddings = model(x[validation])
            compare(embeddings.numpy(), F.normalize(x[validation], dim=1).numpy(),
                    labels[validation], artists[validation])
        stage = "train_fold_backward"
        model.train()
        batch = groups["train"][:32]
        logits, embeddings = model(x[batch])
        loss = losses(logits, embeddings, y[batch], who[batch], trial["method"])
        if not torch.isfinite(loss):
            raise ValueError("Non-finite training loss")
        loss.backward()
        if any(parameter.grad is not None and not torch.isfinite(parameter.grad).all()
               for parameter in model.parameters()):
            raise ValueError("Non-finite preflight gradient")
        return dict(seed=seed, passed=True, stage="complete", tracks=len(vectors))
    except Exception as exc:
        # Raw tracebacks remain inside the private Kaggle notebook. The public
        # ledger receives only the fixed stage and exception class.
        traceback.print_exc()
        return dict(seed=seed, passed=False, stage=stage, error_type=type(exc).__name__)


def main(spec):
    torch.set_num_threads(1)
    checks = [probe(trial) for trial in spec["trials"]]
    Path("campaign_result.json").write_text(json.dumps(dict(
        target=spec["target"], device="cpu", optimizer_steps=0,
        passed=all(check["passed"] for check in checks), checks=checks)))


if __name__ == "__main__":
    main(json.loads(Path(sys.argv[1]).read_text()))
