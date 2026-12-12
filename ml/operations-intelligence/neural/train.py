"""Train/evaluate the operations-only FP64 network. No provider access or data upload.
Input: private JSONL export of decrypted, authenticated D1 windows (schema v1).
Synthetic smoke tests are never eligible for production.
"""
import argparse
import hashlib
import json
import math
from pathlib import Path
import torch
from model import OperationsNet, PARAMETERS

SLOT = 300_000
TARGETS = [0, 7, 8, 17, 23, 24]
SEQ = 12
MIN_COVERAGE = 0.75
MIN_TARGET_COVERAGE = 0.70
FEATURE_NAMES = [
 'active_sessions','active_installations','signed_in_installations','active_accounts','active_identities_estimate','historical_installations_estimate','apk_downloads',
 'cf_primary_requests','cf_primary_errors','cf_primary_subrequests','cf_primary_cpu_p50','cf_primary_cpu_p99',
 'cf_rooms_requests','cf_rooms_errors','cf_rooms_subrequests','cf_rooms_cpu_p50','cf_rooms_cpu_p99',
 'cf_active_rooms','cf_room_members','cf_allocated_rooms','cf_room_limit','render_active_rooms','render_room_members',
 'render_cpu','render_memory','render_http_requests','render_http_latency','render_bandwidth','render_failed_deploys',
 'github_music_success','github_music_failed','github_music_pending','github_models_success','github_models_failed','github_models_pending',
 'vercel_ready','vercel_failed','music_reporting','music_enabled','music_model_ready'
]

def require(ok, msg):
    if not ok:
        raise ValueError(msg)

def load_rows(path):
    rows = []
    with open(path, encoding='utf-8') as src:
        for line in src:
            if not line.strip():
                continue
            require(len(rows) < 30_000, 'dataset exceeds bounded export')
            r = json.loads(line)
            start, observed = r.get('windowStart'), r.get('observedAt')
            v, m = r.get('values'), r.get('mask')
            require(r.get('schemaVersion') == 1 and type(start) is int and start >= 0 and start % SLOT == 0 and type(observed) is int and start + SLOT <= observed < start + 2*SLOT, 'invalid window timestamps')
            require(isinstance(v,list) and isinstance(m,list) and len(v) == len(m) == 40, 'invalid feature dimensions')
            require(all(type(b) is int and b in (0,1) and ((b == 0 and a is None) or (b == 1 and type(a) in (int,float) and math.isfinite(a) and a >= 0)) for a,b in zip(v,m)), 'invalid feature/mask')
            require(r.get('featureCount') == sum(m) and sum(m)>0, 'invalid coverage')
            rows.append((start,observed,v,m))
    rows.sort(key=lambda x:x[0])
    require(len({r[0] for r in rows}) == len(rows), 'duplicate windows')
    return rows

def synthetic():
    rows=[]
    for t in range(360):
        v=[float(5+i+(2+i/40)*math.sin(t*.12+i*.1)+.1*math.cos(t*.33)) for i in range(40)]
        m=[1]*40
        if t%9==0: v[14]=None; m[14]=0
        rows.append((t*SLOT,(t+1)*SLOT,v,m))
    return rows

def tensorize(rows):
    x=torch.tensor([[a if a is not None else 0. for a in r[2]] for r in rows],dtype=torch.float64)
    m=torch.tensor([r[3] for r in rows],dtype=torch.float64)
    return x,m

def masked_mean(x,m):
    return (x*m).sum()/m.sum().clamp_min(1.)

def prepare(rows,smoke):
    require(len(rows)>=(240 if smoke else 6912),'insufficient real windows: need at least 6,912 in a 30-day span')
    span=(rows[-1][0]-rows[0][0])//SLOT+1
    if not smoke:
        require(span>=8640 and len(rows)/span>=.8,'need 30 days and at least 80% slot coverage')
    x,m=tensorize(rows)
    require(float(m.mean())>=MIN_COVERAGE,'insufficient feature coverage')
    # Split chronologically by slots, not randomly by overlapping windows.
    cut1=rows[0][0]+int(span*.6)*SLOT
    cut2=rows[0][0]+int(span*.8)*SLOT
    tr=sum(r[0]<cut1 for r in rows); va=sum(r[0]<cut2 for r in rows)
    require(tr>SEQ and va-tr>SEQ and len(rows)-va>SEQ,'insufficient chronological partitions')
    for lo,hi in [(0,tr),(tr,va),(va,len(rows))]:
        require(bool((m[lo:hi, TARGETS].mean(0)>=MIN_TARGET_COVERAGE).all()),'target coverage insufficient in partition')
    cnt=m[:tr].sum(0)
    require(bool((cnt>0).all()),'some training features entirely absent')
    mean=(x[:tr]*m[:tr]).sum(0)/cnt
    sd=(((x[:tr]-mean).square()*m[:tr]).sum(0)/cnt).sqrt().clamp_min(1e-6)
    z=torch.where(m.bool(), ((x-mean)/sd).clamp(-20.,20.), 0.)
    def sequences(lo,hi):
        ids=[i for i in range(lo+SEQ,hi)
             if rows[i][0]-rows[i-SEQ][0]==SEQ*SLOT
             and all(rows[j][0]-rows[j-1][0]==SLOT for j in range(i-SEQ+1,i+1))
             and bool((m[i-SEQ:i].mean(1)>=MIN_COVERAGE).all())
             and bool((m[i,TARGETS]*m[i-1,TARGETS]).any())]
        require(len(ids)>=(12 if smoke else 144),'insufficient contiguous sequences')
        xx=torch.stack([z[i-SEQ:i] for i in ids])
        yy=z[ids][:,TARGETS]
        mm=m[ids][:,TARGETS]*m[[i-1 for i in ids]][:,TARGETS]
        return xx,yy,mm
    return x,m,z,mean,sd,tr,va,[sequences(0,tr),sequences(tr,va),sequences(va,len(rows))]

def evaluate(model, z, m, seq):
    with torch.no_grad():
        a=model.reconstruct(z)
        err=(a-z).square()
        ae=float(masked_mean(err,m))
        mean_base=float(masked_mean(z.square(),m))
        xx,yy,mm=seq
        pred,_=model.predict(xx)
        base=xx[:,-1,TARGETS]
        den=mm.sum(0)
        require(bool((den>0).all()),'missing target evaluation')
        mae=((pred-yy).abs()*mm).sum(0)/den
        baseline=((base-yy).abs()*mm).sum(0)/den
        return {'reconstructionMSE':ae,'meanBaselineMSE':mean_base,
                'forecastMAE':mae.tolist(),'persistenceMAE':baseline.tolist(),
                'targetSamples':den.to(torch.int64).tolist(),
                'forecastMeanMAE':float(mae.mean()),'persistenceMeanMAE':float(baseline.mean())}

def train(rows,smoke=False,epochs=12):
    torch.set_num_threads(1)
    torch.set_num_interop_threads(1)
    torch.manual_seed(2026)
    _,m,z,mean,sd,tr,va,seq=prepare(rows,smoke)
    model=OperationsNet()
    assert sum(model.parameter_manifest().values())==PARAMETERS
    opt=torch.optim.Adam(model.parameters(),lr=.001)
    xx,yy,mm=seq[0]
    best=None; best_loss=math.inf; patience=0
    for epoch in range(epochs):
        model.train()
        # Bounded batches, deterministic shuffle confined to the train partition.
        order=torch.randperm(max(tr,len(xx)))
        for ids in order.split(64):
            aidx=ids%tr; pidx=ids%len(xx)
            opt.zero_grad(set_to_none=True)
            ae=masked_mean((model.reconstruct(z[aidx])-z[aidx]).square(),m[aidx])
            pred,_=model.predict(xx[pidx])
            loss=ae+masked_mean((pred-yy[pidx]).square(),mm[pidx])
            require(bool(torch.isfinite(loss)),'non-finite loss')
            loss.backward();torch.nn.utils.clip_grad_norm_(model.parameters(),1.0);opt.step()
        model.eval()
        val=evaluate(model,z[tr:va],m[tr:va],seq[1])
        objective=val['reconstructionMSE']+val['forecastMeanMAE']
        if objective<best_loss-1e-7:
            best_loss=objective;best={k:v.detach().clone() for k,v in model.state_dict().items()};patience=0
        else:
            patience+=1
        if patience>=4:break
    require(best is not None,'no checkpoint')
    model.load_state_dict(best);model.eval()
    val=evaluate(model,z[tr:va],m[tr:va],seq[1])
    test=evaluate(model,z[va:],m[va:],seq[2])
    with torch.no_grad():
        errors=(model.reconstruct(z[tr:va])-z[tr:va]).square()
        rowmask=m[tr:va].sum(1)>=30
        require(bool(rowmask.any()),'no calibration samples')
        score=(errors*m[tr:va]).sum(1)/m[tr:va].sum(1).clamp_min(1.)
        threshold=float(torch.quantile(score[rowmask],.99))
    def passes(e):
        return (e['meanBaselineMSE']>0 and e['persistenceMeanMAE']>0
                and e['reconstructionMSE']<=.95*e['meanBaselineMSE']
                and e['forecastMeanMAE']<=.95*e['persistenceMeanMAE']
                and all(a<=1.1*b+1e-12 for a,b in zip(e['forecastMAE'],e['persistenceMAE'])))
    passed=not smoke and passes(val) and passes(test)
    return {'architectureVersion':1,'precision':'FP64','parameterCount':PARAMETERS,
            'kind':'synthetic_training_test' if smoke else 'real_candidate','approved':False,
            'evaluationPassed':passed,'featureNames':FEATURE_NAMES,'targetIndices':TARGETS,'sequenceLength':SEQ,
            'normalization':{'mean':mean.tolist(),'scale':sd.tolist()},'anomalyThreshold':max(threshold,1e-12),
            'evaluation':{'validation':val,'test':test,'epochs':epoch+1,'windows':len(rows),'trainWindows':tr,
            'validationWindows':va-tr,'testWindows':len(rows)-va,'coverage':float(m.mean()),'spanSlots':(rows[-1][0]-rows[0][0])//SLOT+1},
            'weights':{k:v.reshape(-1).tolist() for k,v in model.state_dict().items()}}

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--input');p.add_argument('--output',required=True);p.add_argument('--smoke',action='store_true');p.add_argument('--epochs',type=int,default=12);a=p.parse_args()
    require(1<=a.epochs<=24,'epochs must be 1–24')
    require(bool(a.input)!=a.smoke,'choose private real input OR synthetic smoke')
    rows=synthetic() if a.smoke else load_rows(a.input)
    result=train(rows,a.smoke,a.epochs)
    out=Path(a.output);out.write_text(json.dumps(result,allow_nan=False,separators=(',',':')),encoding='utf-8')
    print(json.dumps({'kind':result['kind'],'evaluationPassed':result['evaluationPassed'],'approved':False,'evaluation':result['evaluation'],'sha256':hashlib.sha256(out.read_bytes()).hexdigest()},allow_nan=False))
