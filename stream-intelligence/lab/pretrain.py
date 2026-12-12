"""EXPERIMENTAL SIMULATION ONLY. Never a production dataset or provider benchmark."""
import hashlib
import json
import sys
from pathlib import Path
import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "training"))
from schema import FEATURES, OUTPUTS, SCHEMA_PATH
from train import (SEEDS, LEARNING_RATES, train, init, loss_grad, forward,
                   historical_baseline, prediction_metrics, export, experimental_predictions)

NAMES = {f["name"]: i for i,f in enumerate(FEATURES)}
SCALES = np.array([o["scale"] for o in OUTPUTS], dtype=np.float32)

def scenarios(n, seed):
    """Randomized toy network/resource model, not empirical service behavior.
    All eight provider identity indicators stay zero. No service is contacted."""
    rng = np.random.default_rng(seed)
    x = np.tile(np.array([f["default"]/f["max"] for f in FEATURES],np.float32),(n,1))
    def put(name,v):
        f=FEATURES[NAMES[name]]
        x[:,NAMES[name]]=np.clip(np.asarray(v)/f["max"],0,1)
    def bern(p):
        return rng.random(n) < p
    def jitter(low,high):
        return rng.uniform(low,high,n)
    network=rng.integers(0,4,n)
    for i,name in enumerate(("wifi","mobile","ethernet","other_network")): put(name,network==i)
    connected=bern(.97)
    rtt=np.clip(rng.lognormal(np.log(90),1,n)*(1+0.8*(network==1)),5,3000)
    down=np.clip(rng.lognormal(np.log(12000),1.4,n)/(1+1.2*(network==1)),80,500000)
    up=np.clip(down*jitter(.08,.9),40,500000)
    changed=bern(.13)
    metered=(network==1)|bern(.07)
    ram=np.clip(rng.lognormal(np.log(1100),.9,n),48,12000)
    cpu=jitter(.02,.98)
    thermal=rng.integers(0,7,n)
    pressure=(ram<220)|bern(.03)
    saver=bern(.18); battery=jitter(.03,1)
    threads=rng.integers(1,13,n)
    bitrate=rng.choice([64,96,128,160,256,320,900,1411],n)
    sample=rng.choice([22050,44100,48000,96000],n)
    channels=rng.choice([1,2,6],n,p=[.08,.88,.04])
    duration=rng.integers(30000,600000,n)
    live=bern(.06); warm=bern(.8); match=bern(.96)
    preload=bern(.25); mix=bern(.25); autoplay=bern(.3)
    for name,val in {
        "connected":connected,"metered":metered,"rtt_ms":rtt,"downlink_kbps":down,
        "uplink_kbps":up,"network_recent_change":changed,
        "runtime_initialized":warm,"format_capability_match":match,
        "duration_ms":duration,"requested_bitrate_kbps":bitrate,
        "requested_sample_rate_hz":sample,"requested_channels":channels,
        "prefer_lossless":bitrate>=900,"prefer_opus":bern(.4),"prefer_aac":bern(.4),
        "is_live":live,"available_ram_mib":ram,"cpu_utilization":cpu,
        "battery_fraction":battery,"charging":bern(.3),"thermal_severity":thermal,
        "cpu_threads_available":threads,"memory_pressure":pressure,"battery_saver":saver,
        "preload":preload,"foreground_priority":~preload,"automix":mix,"autoplay":autoplay
    }.items(): put(name,val)
    # Latent toy backends are anonymous. History is a separately sampled prior,
    # not the current outcome or a named extractor's behavior.
    reliability=jitter(.50,.995)
    overhead=rng.lognormal(np.log(240),.7,n)
    attempts=rng.integers(0,250,n)
    prior_good=(rng.binomial(attempts,reliability)+1)/(attempts+2)
    prior_stable=(rng.binomial(attempts,reliability*.86)+1)/(attempts+2)
    prior_resolve=np.clip(overhead+2*rtt*jitter(.4,1.8)+jitter(50,800),0,60000)
    for name,val in {
        "prior_attempts":attempts,"prior_confirmed_rate":prior_good,
        "prior_resolve_mean_ms":prior_resolve,"prior_resolve_p50_ms":prior_resolve*.9,
        "prior_resolve_p95_ms":prior_resolve*2.1,
        "prior_first_audio_p50_ms":prior_resolve+jitter(100,900),
        "prior_first_audio_p95_ms":prior_resolve*2+jitter(300,1800),
        "prior_stable_rate":prior_stable,"prior_transient_error_rate":1-prior_good,
        "recent_confirmed_rate":np.clip(prior_good+jitter(-.15,.15),0,1),
        "recent_resolve_mean_ms":prior_resolve*jitter(.7,1.6),
        "recent_stable_rate":np.clip(prior_stable+jitter(-.12,.12),0,1),
        "prior_quality_mean":jitter(.45,1),"prior_cpu_ms_mean":overhead*jitter(.1,.8),
        "prior_ram_mib_mean":jitter(8,150),"history_age_seconds":rng.integers(0,86400,n)
    }.items(): put(name,val)
    for name in ("recent_timeouts","recent_http_5xx","recent_rate_limits",
                 "recent_access_denials","recent_empty_responses","recent_invalid_formats",
                 "recent_decoder_errors","recent_interruptions"):
        put(name,np.minimum(100,rng.poisson((1-prior_good)*8)))
    # Randomized toy outcomes. These values are explicitly SIMULATED, not measurements.
    transient_p=np.clip(1-reliability+.12*changed+.14*(rtt>500)+.20*(down<bitrate*2),.005,.98)
    transient=bern(transient_p)&connected
    valid=connected&match&(~transient)&(~(pressure&bern(.4)))
    resolve=np.clip(overhead+2*rtt+600*(~warm)+900*cpu+220*thermal+
                    1000*changed+2000*transient+rng.lognormal(np.log(100),.8,n),1,60000)
    first=np.clip(resolve+150+80000/np.maximum(down,80)+500*cpu+250*(~warm)+jitter(20,550),1,60000)
    stability_p=np.clip(.98-.23*(down<bitrate*3)-.18*changed-.16*pressure-.10*(thermal>=4),.1,.99)
    stable=valid&bern(stability_p)
    quality=np.clip(np.minimum(1,down/np.maximum(bitrate*5,1))*jitter(.75,1),0,1)
    cpu_ms=np.clip(overhead*.25+cpu*400+thermal*45+jitter(1,220),0,10000)
    ram_mib=np.clip(12+bitrate/20+channels*4+70*(~warm)+jitter(1,50),0,512)
    y=np.column_stack([valid,resolve,first,stable,quality,cpu_ms,ram_mib,transient]).astype(np.float32)/SCALES
    mask=np.ones_like(y)
    mask[~valid,2]=0
    mask[~valid,4]=0
    return x,y,mask

def main():
    out=Path("asi-lab-result")
    out.mkdir(exist_ok=False)
    # Independent second campaign: disjoint random streams from the bundled lab run.
    tr=scenarios(70000,26120401)
    va=scenarios(15000,26120402)
    te=scenarios(15000,26120403)
    results=[]; models=[]
    for rate in LEARNING_RATES:
        for seed in SEEDS:
            before=loss_grad(init(seed),*va,False)
            p,report=train(seed,tr,va,learning_rate=rate,max_epochs=100,patience=10)
            report["initial_validation_loss"]=before
            report["data_origin"]="synthetic_simulation"
            results.append(report);models.append(p)
            (out/"progress.json").write_text(json.dumps(results,indent=2)+"\n")
            print(json.dumps(report),flush=True)
    means={rate:float(np.mean([r["validation_loss"] for r in results if r["learning_rate"]==rate])) for rate in LEARNING_RATES}
    rate=min(means,key=means.get)
    selected=min((i for i,r in enumerate(results) if r["learning_rate"]==rate),key=lambda i:results[i]["validation_loss"])
    p=models[selected]
    tx,ty,tm=te
    model_path=out/"EXPERIMENTAL_SIMULATION_ONLY.onnx"
    parity=export(p,model_path,tx[:128])
    previous, previous_digest = experimental_predictions(tx)
    np.savez(out/"EXPERIMENTAL_SIMULATION_ONLY_fp32.npz", *p)
    candidate_metrics = prediction_metrics(forward(p,tx)[-1],ty,tm)
    previous_metrics = prediction_metrics(previous,ty,tm)
    manifest={
        "status":"EXPERIMENTAL_SIMULATION_ONLY","approved":False,"productionEligible":False,
        "providerSpecific":False,"realObservations":0,"syntheticScenarios":100000,
        "splitCounts":{"train":70000,"validation":15000,"test":15000},
        "scenarioSeeds":{"train":26120401,"validation":26120402,"test":26120403},
        "parameters":sum(a.size for a in p),"weightBytes":sum(a.nbytes for a in p),
        "precision":"FP32","runs":results,"selected":results[selected],
        "learningRateValidationMeans":means,"epochsExecuted":sum(r["epochs"] for r in results),
        "testLoss":loss_grad(p,*te,False),
        "simulationTestMetrics":candidate_metrics,
        "bundledExperimentalBaseline":previous_metrics,
        "bundledExperimentalAssetSha256":previous_digest,
        "checkpointSha256":hashlib.sha256((out/"EXPERIMENTAL_SIMULATION_ONLY_fp32.npz").read_bytes()).hexdigest(),
        "simulationHistoricalBaseline":prediction_metrics(historical_baseline(tx,tr),ty,tm),
        "parityMaxAbsError":parity,
        "schemaSha256":hashlib.sha256(SCHEMA_PATH.read_bytes()).hexdigest(),
        "modelSha256":hashlib.sha256(model_path.read_bytes()).hexdigest(),
        "blocker":"No reviewed operational provider observations; must fine-tune and validate before APK use."
    }
    (out/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    print(json.dumps(manifest,indent=2),flush=True)

if __name__=="__main__":
    main()
