"""FP32 CPU multitask training on additional real, licensed FMA recordings."""
from datetime import datetime, timezone
import json
import math
import os
from pathlib import Path
import sys

import numpy as np
import torch
from torch.nn import functional as F
from ranking import Ranker, compare, data, input_hash, warm_start
from ranking_refine import anchored_loss


def load_ranker(sha, seed):
    obj=torch.load(input_hash("checkpoint.pt",sha),map_location="cpu",weights_only=True)
    cfg=obj["generation"]
    if cfg["seed"]!=seed or cfg["method"]!="balanced":
        raise ValueError("Reference checkpoint seed or method mismatch")
    ranker=Ranker(len(obj["tags"]),"balanced",cfg.get("width")).eval()
    ranker.load_state_dict(obj["best"]["state"])
    return ranker,obj["tags"]


def macro_f1(logits,y):
    predict=logits>=0
    positive=y>0
    tp=(predict & positive).sum(0)
    denom=predict.sum(0)+positive.sum(0)
    return float((2*tp/denom.clamp_min(1)).mean())


def train_seed(spec,trial,dataset):
    x_raw,y_raw,artists,groups,tags=dataset
    if len(x_raw)!=spec["target"] or not spec["warm_target"]<len(x_raw):
        raise ValueError("Training requires additional recordings")
    seed=trial["seed"]
    torch.manual_seed(seed)
    x,y,who=map(torch.from_numpy,(x_raw,y_raw,artists))
    train,validation=map(torch.as_tensor,(groups["train"],groups["validation"]))
    warm,warm_tags=load_ranker(trial["warm_sha"],seed)
    approved,approved_tags=load_ranker(trial["approved_sha"],seed)
    model=Ranker(len(tags),"balanced",256)
    warm_start(model,tags,seed,trial["warm_sha"])
    with torch.no_grad():
        baseline_logits,baseline_vectors=approved(x[validation])
        warm_logits,warm_vectors=warm(x[validation])
        fixed_vectors=approved(x)[1]
    val_y=y[validation]
    common=[a for i,a in enumerate(tags) if a in warm_tags and a in approved_tags and
            0<val_y[:,i].sum()<len(validation)]
    if not common:
        raise ValueError("No evaluable shared genre labels")
    indices=[tags.index(a) for a in common]
    f1_base=macro_f1(baseline_logits[:,[approved_tags.index(a) for a in common]],val_y[:,indices])
    f1_warm=macro_f1(warm_logits[:,[warm_tags.index(a) for a in common]],val_y[:,indices])
    ced=F.normalize(x[validation],dim=1).numpy()
    def measure():
        model.eval()
        with torch.no_grad():
            logits,vectors=model(x[validation])
        scores=[compare(vectors.numpy(),b,y_raw[validation.numpy()],artists[validation.numpy()])
                for b in (ced,baseline_vectors.numpy(),warm_vectors.numpy())]
        return dict(ced=scores[0],approved=scores[1],warm=scores[2],macro_f1=macro_f1(logits[:,indices],val_y[:,indices]),
                    approved_macro_f1=f1_base,warm_macro_f1=f1_warm,eligible_genres=len(common))

    optimizer=torch.optim.AdamW(model.parameters(),lr=3e-4)
    batch_size=128
    total=spec["epochs"]*math.ceil(len(train)/batch_size)
    warmup=max(1,int(.05*total))
    scheduler=torch.optim.lr_scheduler.LambdaLR(optimizer,lambda step:
        (step+1)/warmup if step<warmup else .5*(1+math.cos(math.pi*(step-warmup)/max(1,total-warmup))))
    initial=measure()
    best=dict(metrics=initial,state={k:v.detach().clone() for k,v in model.state_dict().items()})
    best_epoch=0
    steps=0
    epoch=0
    cutoff=datetime.fromisoformat(spec["deadline"])
    checkpoint=f"checkpoint-{seed}.pt"
    for index in range(1,spec["epochs"]+1):
        if datetime.now(timezone.utc)>=cutoff:
            break
        model.train()
        for batch in train[torch.randperm(len(train))].split(batch_size):
            if datetime.now(timezone.utc)>=cutoff:
                break
            optimizer.zero_grad()
            logits,z=model(x[batch])
            loss=anchored_loss(logits,z,y[batch],who[batch],fixed_vectors[batch])
            if not torch.isfinite(loss):
                raise ValueError("Non-finite multitask training loss")
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(),1.,error_if_nonfinite=True)
            optimizer.step()
            scheduler.step()
            steps+=1
            if steps==1:
                print(f"OPTIMIZER_STEP seed={seed} step=1 loss={loss.item():.8f}",flush=True)
        epoch=index
        current=measure()
        if (current["macro_f1"]>=max(f1_base,f1_warm)
            and current["approved"]["ndcg10"]>=best["metrics"]["approved"]["ndcg10"]+.0005):
            best=dict(metrics=current,state={k:v.detach().clone() for k,v in model.state_dict().items()})
            best_epoch=epoch
        torch.save(dict(generation=dict(method="balanced",seed=seed,width=256,data_sha=spec["data_sha"]),
                        task="similarity-and-genre",tags=tags,model=model.state_dict(),best=best,
                        optimizer=optimizer.state_dict(),scheduler=scheduler.state_dict(),rng=torch.get_rng_state(),
                        epoch=epoch,best_epoch=best_epoch,optimizer_steps=steps,warm_sha=trial["warm_sha"]),
                   checkpoint+".tmp")
        os.replace(checkpoint+".tmp",checkpoint)
        print(f"EPOCH seed={seed} epoch={epoch} optimizer_steps={steps}",flush=True)
        if epoch-best_epoch>=8:
            break
    if steps==0:
        return dict(seed=seed,epoch=epoch,optimizer_steps=steps,passed=False)
    metrics=best["metrics"]
    passed=(best_epoch>0 and all(metrics[ref]["lower95"]>0 for ref in ("ced","approved","warm"))
            and metrics["macro_f1"]>=max(f1_base,f1_warm))
    return dict(seed=seed,epoch=epoch,best_epoch=best_epoch,optimizer_steps=steps,passed=passed,
                parameters=sum(p.numel() for p in model.parameters()),metrics=metrics)


def main(spec):
    torch.set_default_dtype(torch.float32)
    torch.set_num_threads(2)
    torch.set_num_interop_threads(1)
    dataset=data(spec)
    results=[train_seed(spec,trial,dataset) for trial in spec["trials"]]
    Path("campaign_result.json").write_text(json.dumps(dict(device="cpu",tracks=spec["target"],
        task="similarity-and-genre",initialization="weights-only from verified warm checkpoints",
        results=results,passed_validation=all(row["passed"] for row in results)),allow_nan=False))


if __name__=="__main__":
    main(json.loads(Path(sys.argv[1]).read_text()))
