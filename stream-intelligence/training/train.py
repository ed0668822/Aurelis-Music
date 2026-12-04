"""Train only on independently reviewed measured observations. Never modifies Fusion Core."""
import argparse
import hashlib
import json
from pathlib import Path
import numpy as np
from schema import SCHEMA, SCHEMA_PATH, OUTPUTS, load_observations

SEEDS = (17, 41, 97)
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

def train(seed,train,validation):
    p=init(seed); rng=np.random.default_rng(seed)
    mom=[np.zeros_like(a) for a in p]; var=[np.zeros_like(a) for a in p]
    best=float("inf"); saved=None; stale=0; step=0; epochs=0
    for epoch in range(100):
        order=rng.permutation(len(train[0]))
        for i in range(0,len(order),128):
            idx=order[i:i+128]
            _,g=loss_grad(p,*(a[idx] for a in train));step+=1
            for j in range(len(p)):
                mom[j]=.9*mom[j]+.1*g[j];var[j]=.999*var[j]+.001*g[j]**2
                if j%2==0:p[j]*=1-.001*.0001
                p[j]-=.001*(mom[j]/(1-.9**step))/(np.sqrt(var[j]/(1-.999**step))+1e-8)
        score=loss_grad(p,*validation,False);epochs=epoch+1
        if not np.isfinite(score): raise ValueError("Nonfinite loss")
        if score<best-1e-7:
            best=score;saved=[a.copy() for a in p];stale=0
        else:
            stale+=1
            if stale>=10:break
    return saved,{"seed":seed,"epochs":epochs,"validation_loss":best}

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

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--dataset",required=True)
    parser.add_argument("--output",required=True)
    parser.add_argument("--reviewed-dataset-sha256",required=True)
    args=parser.parse_args()
    dataset=Path(args.dataset)
    digest=hashlib.sha256(dataset.read_bytes()).hexdigest()
    if digest!=args.reviewed_dataset_sha256:raise ValueError("Dataset digest mismatch")
    raw=load_observations(dataset)
    data={s:tuple(np.asarray(a,dtype=np.float32) for a in zip(*r)) for s,r in raw.items()}
    for s,(_,_,m) in data.items():
        if np.any(m.sum(0)==0):raise ValueError("Missing measured task labels in "+s)
    out=Path(args.output);out.mkdir(parents=True,exist_ok=False)
    runs=[];models=[]
    for seed in SEEDS:
        p,metrics=train(seed,data["train"],data["validation"])
        runs.append(metrics);models.append(p)
    selected=min(range(len(runs)),key=lambda i:runs[i]["validation_loss"])
    p=models[selected]
    for i,model in enumerate(models):
        runs[i]["test_loss"]=loss_grad(model,*data["test"],False)
    model_path=out/"asi_v1_fp32.onnx"
    error=export(p,model_path,data["test"][0][:128])
    manifest={"modelVersion":SCHEMA["modelVersion"],"schemaVersion":1,"parameters":sum(a.size for a in p),
              "precision":"FP32","weightBytes":sum(a.nbytes for a in p),"selectedSeed":SEEDS[selected],
              "datasetSha256":digest,"schemaSha256":hashlib.sha256(SCHEMA_PATH.read_bytes()).hexdigest(),
              "modelSha256":hashlib.sha256(model_path.read_bytes()).hexdigest(),
              "splitCounts":{s:len(r) for s,r in raw.items()},"runs":runs,"parityMaxAbsError":error,
              "approved":False,"approvalBlocker":"Compare against deterministic and contextual baselines and validate Android ARM64"}
    (out/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    print(json.dumps(manifest,indent=2))
if __name__=="__main__":main()
