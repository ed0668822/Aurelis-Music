"""Train only on independently reviewed measured observations. Never modifies Fusion Core."""
import argparse
import hashlib
import json
from pathlib import Path
import numpy as np
from schema import SCHEMA, SCHEMA_PATH, FEATURES, OUTPUTS, load_observations

SEEDS = (17, 41, 97)
LEARNING_RATES = (0.001, 0.0003, 0.0001)
PROB = np.array([o["activation"] == "sigmoid" for o in OUTPUTS])
SIZES = SCHEMA["architecture"]

def init(seed):
    rng = np.random.default_rng(seed)
    return [a for m,n in zip(SIZES,SIZES[1:]) for a in
            (rng.normal(0,np.sqrt(2/m),(m,n)).astype(np.float32),np.zeros(n,dtype=np.float32))]

def forward(p,x):
    z1=x@p[0]+p[1]; a1=np.maximum(z1,0)
    z2=a1@p[2]+p[3]; a2=np.maximum(z2,0)
    z=a2@p[4]+p[5]
    sig=1/(1+np.exp(-np.clip(z,-60,60)))
    pred=np.where(PROB,sig,np.logaddexp(0,z))
    return z1,a1,z2,a2,z,sig,pred

def loss_grad(p,x,y,m,gradient=True):
    z1,a1,z2,a2,z,sig,pred=forward(p,x)
    d=pred-y
    huber=np.where(abs(d)<=1,.5*d*d,abs(d)-.5)
    bce=np.logaddexp(0,z)-y*z
    count=np.maximum(m.sum(axis=0),1)
    weight=m/count/8
    loss=float((np.where(PROB,bce,huber)*weight).sum())
    if not gradient:return loss
    dz=np.where(PROB,sig-y,np.clip(d,-1,1)*sig)*weight
    da2=dz@p[4].T*(z2>0); da1=da2@p[2].T*(z1>0)
    return loss,[x.T@da1,da1.sum(0),a1.T@da2,da2.sum(0),a2.T@dz,dz.sum(0)]

def train(seed,train,validation,learning_rate=0.001,max_epochs=100,patience=10,initial=None):
    if not (0 < learning_rate <= 0.01 and 1 <= max_epochs <= 100 and 1 <= patience <= max_epochs):
        raise ValueError("Invalid training budget")
    p=init(seed) if initial is None else [layer.copy() for layer in initial]
    rng=np.random.default_rng(seed)
    mom=[np.zeros_like(a) for a in p]; var=[np.zeros_like(a) for a in p]
    best=float("inf"); saved=None; stale=0; step=0; epochs=0
    best_epoch=0
    for epoch in range(max_epochs):
        order=rng.permutation(len(train[0]))
        for i in range(0,len(order),128):
            idx=order[i:i+128]
            _,g=loss_grad(p,*(a[idx] for a in train));step+=1
            for j in range(len(p)):
                mom[j]=.9*mom[j]+.1*g[j];var[j]=.999*var[j]+.001*g[j]**2
                if j%2==0:p[j]*=1-learning_rate*.0001
                p[j]-=learning_rate*(mom[j]/(1-.9**step))/(np.sqrt(var[j]/(1-.999**step))+1e-8)
        score=loss_grad(p,*validation,False);epochs=epoch+1
        if not np.isfinite(score): raise ValueError("Nonfinite loss")
        if score<best-1e-7:
            best=score;saved=[a.copy() for a in p];stale=0;best_epoch=epochs
        else:
            stale+=1
            if stale>=patience:break
    if saved is None or any(a.dtype != np.float32 or not np.isfinite(a).all() for a in saved):
        raise ValueError("Invalid FP32 checkpoint")
    return saved,{"seed":seed,"learning_rate":learning_rate,"epochs":epochs,"best_epoch":best_epoch,"validation_loss":best}

def export(p,path,features):
    import onnx
    import onnxruntime as ort
    from onnx import helper as h, TensorProto as T, numpy_helper as nh
    nodes=[]; init=[]
    previous="features"
    for i in range(3):
        w,b=f"w{i}",f"b{i}"
        init.extend([nh.from_array(p[2*i],w),nh.from_array(p[2*i+1],b)])
        out=f"z{i}"
        nodes.append(h.make_node("Gemm",[previous,w,b],[out]))
        if i<2:
            previous=f"a{i}";nodes.append(h.make_node("Relu",[out],[previous]))
    nodes.extend([h.make_node("Sigmoid",["z2"],["prob"]),
                  h.make_node("Softplus",["z2"],["positive"]),
                  h.make_node("Where",["prob_mask","prob","positive"],["predictions"])])
    init.append(nh.from_array(PROB,"prob_mask"))
    model=h.make_model(h.make_graph(nodes,"ASI", [h.make_tensor_value_info("features",T.FLOAT,[None,64])],
                 [h.make_tensor_value_info("predictions",T.FLOAT,[None,8])],init),
                 opset_imports=[h.make_opsetid("",17)])
    model.ir_version=9
    onnx.checker.check_model(model);onnx.save(model,path)
    opts=ort.SessionOptions();opts.intra_op_num_threads=1;opts.inter_op_num_threads=1
    session=ort.InferenceSession(str(path),opts,providers=["CPUExecutionProvider"])
    actual=session.run(None,{"features":features})[0]
    expected=forward(p,features)[-1]
    np.testing.assert_allclose(actual,expected,atol=1e-5,rtol=1e-5)
    return float(np.max(np.abs(actual-expected)))

def prediction_metrics(pred,y,m):
    """Report each measured output in original units; no inferred causal routing gain."""
    result={}
    for i,output in enumerate(OUTPUTS):
        active=m[:,i]>0
        if not active.any():
            result[output["name"]]={"count":0}
            continue
        a,b=pred[active,i],y[active,i]
        scale=output["scale"]
        result[output["name"]]={"count":int(active.sum()),
             "mae":float(np.abs(a-b).mean()*scale),
             "rmse":float(np.sqrt(np.square(a-b).mean())*scale)}
        if output["name"] in ("valid_audio","stable_playback","transient_error"):
            q=np.clip(a,1e-6,1-1e-6)
            result[output["name"]]["brier"]=float(np.square(a-b).mean())
            result[output["name"]]["log_loss"]=float((-b*np.log(q)-(1-b)*np.log1p(-q)).mean())
    return result

def historical_baseline(x,train):
    # Training-only mean for unavailable labels, pre-request historical features
    # where a direct counterpart exists. No test outcomes are used.
    from schema import FEATURES
    _,y,m=train
    means=(y*m).sum(0)/np.maximum(m.sum(0),1)
    pred=np.broadcast_to(means,(len(x),8)).copy()
    indices={f["name"]:i for i,f in enumerate(FEATURES)}
    for i,name in {0:"prior_confirmed_rate",1:"prior_resolve_mean_ms",
                   2:"prior_first_audio_p50_ms",3:"prior_stable_rate",
                   4:"prior_quality_mean",5:"prior_cpu_ms_mean",
                   6:"prior_ram_mib_mean",7:"prior_transient_error_rate"}.items():
        f=FEATURES[indices[name]]
        values=x[:,indices[name]]*f["max"]/OUTPUTS[i]["scale"]
        pred[:,i]=np.where(x[:,indices["prior_attempts"]]>0,values,means[i])
    return pred

def experimental_predictions(x):
    import gzip
    import onnxruntime as ort
    asset = Path(__file__).resolve().parents[2] / "app/src/main/assets/aurelis_stream_intelligence/asi_lab_fp32.onnx.gz"
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    options.inter_op_num_threads = 1
    session = ort.InferenceSession(gzip.decompress(asset.read_bytes()), options, providers=["CPUExecutionProvider"])
    result = session.run(None, {session.get_inputs()[0].name: x})[0]
    if result.shape != (len(x), len(OUTPUTS)) or result.dtype != np.float32 or not np.isfinite(result).all():
        raise ValueError("Existing experimental baseline has an invalid output")
    return result, hashlib.sha256(asset.read_bytes()).hexdigest()


PROVIDER_COLUMNS = [(i, f["name"]) for i, f in enumerate(FEATURES)
                    if f["group"] == "provider" and f["name"].startswith("is_")]

def provider_coverage(data):
    """Require explicit single-provider attribution and comparable held-out coverage."""
    coverage = {}
    cohorts = []
    for split, (x, y, mask) in data.items():
        flags = x[:, [i for i, _ in PROVIDER_COLUMNS]]
        if not np.all((flags == 0) | (flags == 1)) or not np.all(flags.sum(axis=1) == 1):
            raise ValueError("Expected one measured provider per observation: " + split)
        counts = {}
        for j, (_, name) in enumerate(PROVIDER_COLUMNS):
            selected = flags[:, j] == 1
            if selected.any():
                valid = y[selected, 0]
                if not np.all(mask[selected, 0] == 1):
                    raise ValueError("Missing provider playback outcomes: " + split)
                counts[name] = {"attempts": int(selected.sum()),
                                "confirmed": int((valid == 1).sum()),
                                "not_confirmed": int((valid == 0).sum())}
        coverage[split] = counts
        cohorts.append(set(counts))
    if not cohorts or len(cohorts[0]) < 2 or any(c != cohorts[0] for c in cohorts):
        raise ValueError("Need at least two reviewed providers represented in every split")
    return coverage

def metrics_by_provider(x, y, mask, predictions):
    results = {}
    for index, name in PROVIDER_COLUMNS:
        selected = x[:, index] == 1
        if selected.any():
            results[name] = {label: prediction_metrics(pred[selected], y[selected], mask[selected])
                             for label, pred in predictions.items()}
    return results

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--dataset",required=True)
    parser.add_argument("--output",required=True)
    parser.add_argument("--reviewed-dataset-sha256",required=True)
    parser.add_argument("--synthetic-warm-start", action="store_true")
    args=parser.parse_args()
    dataset=Path(args.dataset)
    digest=hashlib.sha256(dataset.read_bytes()).hexdigest()
    if digest!=args.reviewed_dataset_sha256:raise ValueError("Dataset digest mismatch")
    raw=load_observations(dataset)
    data={s:tuple(np.asarray(a,dtype=np.float32) for a in zip(*r)) for s,r in raw.items()}
    for s,(_,_,m) in data.items():
        if np.any(m.sum(0)==0):raise ValueError("Missing measured task labels in "+s)
    coverage = provider_coverage(data)
    out=Path(args.output);out.mkdir(parents=True,exist_ok=False)
    runs=[];models=[]
    modes = ["measured"]
    warm_starts = {}
    if args.synthetic_warm_start:
        import sys
        sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "lab"))
        from pretrain import scenarios
        synthetic_train = scenarios(6000, 260401)
        synthetic_validation = scenarios(1500, 260402)
        warm_starts = {seed: train(seed, synthetic_train, synthetic_validation, max_epochs=40)[0] for seed in SEEDS}
        modes.append("synthetic_then_measured")
    # Select mode and learning rate on real validation data, before evaluating test.
    for mode in modes:
        for rate in LEARNING_RATES:
            for seed in SEEDS:
                initial = warm_starts.get(seed) if mode == "synthetic_then_measured" else None
                p, metrics = train(seed, data["train"], data["validation"], learning_rate=rate, initial=initial)
                metrics["mode"] = mode
                runs.append(metrics)
                models.append(p)
                print(json.dumps(metrics), flush=True)
    rate_scores = {
        (mode, rate): float(np.mean([r["validation_loss"] for r in runs if r["mode"] == mode and r["learning_rate"] == rate]))
        for mode in modes for rate in LEARNING_RATES
    }
    selected_mode, selected_rate = min(rate_scores, key=rate_scores.get)
    selected = min((i for i, r in enumerate(runs)
                    if (r["mode"], r["learning_rate"]) == (selected_mode, selected_rate)),
                   key=lambda i: runs[i]["validation_loss"])
    p=models[selected]
    np.savez_compressed(out / "checkpoint_fp32.npz", *p)
    tx,ty,tm=data["test"]
    selected_predictions = forward(p,tx)[-1]
    historical_predictions = historical_baseline(tx,data["train"])
    test_metrics=prediction_metrics(selected_predictions,ty,tm)
    baseline_metrics=prediction_metrics(historical_predictions,ty,tm)
    experimental, experimental_asset_sha256 = experimental_predictions(tx)
    selected_test_loss=loss_grad(p,tx,ty,tm,False)
    model_path=out/"asi_v1_fp32.onnx"
    error=export(p,model_path,data["test"][0][:128])
    manifest={"modelVersion":SCHEMA["modelVersion"],"schemaVersion":1,"parameters":sum(a.size for a in p),
              "precision":"FP32","weightBytes":sum(a.nbytes for a in p),"selectedSeed":runs[selected]["seed"],"selectedLearningRate":selected_rate,
              "selectedMode": selected_mode,
              "learningRateValidationMeans":{f"{mode}/{rate}": value for (mode,rate),value in rate_scores.items()},
              "checkpointSha256": hashlib.sha256((out / "checkpoint_fp32.npz").read_bytes()).hexdigest(),
              "selectedTestLoss":selected_test_loss,
              "testMetrics":test_metrics,"historicalBaselineMetrics":baseline_metrics,
              "experimentalBaselineMetrics": prediction_metrics(experimental, ty, tm),
              "experimentalBaselineAssetSha256": experimental_asset_sha256,
              "providerCoverage": coverage,
              "testMetricsByProvider": metrics_by_provider(tx,ty,tm, {
                  "candidate": selected_predictions, "historical": historical_predictions,
                  "experimental": experimental}),
              "routingComparison": "NOT_EVALUATED: independent real routing trial required",
              "datasetSha256":digest,"schemaSha256":hashlib.sha256(SCHEMA_PATH.read_bytes()).hexdigest(),
              "modelSha256":hashlib.sha256(model_path.read_bytes()).hexdigest(),
              "splitCounts":{s:len(r) for s,r in raw.items()},"runs":runs,"parityMaxAbsError":error,
              "approved":False,"approvalBlocker":"Compare against deterministic and contextual baselines and validate Android ARM64"}
    (out/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    print(json.dumps(manifest,indent=2))
if __name__=="__main__":main()
