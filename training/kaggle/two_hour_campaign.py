"""Single bounded campaign, with persisted Kaggle intent and a closed test fold."""
from datetime import datetime, timezone


def requested(state, cfg):
    spec = cfg.get("two_hour_campaign")
    return bool(spec and state.get("two_hour_campaign",{}).get("id") != spec["id"]
                and not state.get("armed") and not state.get("blocked")
                and not any(state.get(slot) for slot in ("active","parallel","evaluation","expansion","context")))


def repairable(state,cfg):
    job=state.get("expansion") or {}
    request=cfg.get("two_hour_campaign") or {}
    return bool(state.get("blocked") and request.get("reconcile_repair")
                and job.get("id")==request["reconcile_repair"] and job.get("status")=="COMPLETE"
                and state.get("reason")=="Campaign request failed (KeyError, HTTP None)")


def prep_spec(state, cfg):
    request = cfg["two_hour_campaign"]
    data = state["jobs"][request["parent"]]
    return dict(kind="prepare",purpose="campaign-new-fma",campaign_id=request["id"],
                device="cuda", target=request["target"],work_seconds=950,
                deadline=request["validation_cutoff"],parent_hash=data["sha256"]["features.npz"],
                sources=[cfg["legacy"]["features"],data["ref"]])


def time_available(cutoff, seconds=0):
    return (datetime.fromisoformat(cutoff)-datetime.now(timezone.utc)).total_seconds()>seconds


def update_progress(state):
    request = state.get("two_hour_campaign")
    if not request:
        return
    active = state.get("expansion") or state.get("parallel")
    if active and active["spec"].get("campaign_id")==request["id"]:
        status=active["status"].lower()
        if state.get("blocked") and status not in {"error","failed","cancelled","complete"}:
            status="blocked"
        request.update(stage=active["spec"]["purpose"],kaggle_status=status,notebook=active["ref"])
    for job in state["jobs"].values():
        if job["spec"].get("campaign_id")!=request["id"]:
            continue
        if job["spec"]["kind"]=="prepare":
            result=job["result"]
            request.update(verified_recordings=result["tracks"],new_recordings=result["tracks"]-result["cached_tracks"],
                           dataset_hash=job["sha256"]["features.npz"],data_notebook=job["ref"])
        if job["spec"]["kind"]=="multitask":
            request.update(optimizer_steps={str(row["seed"]):row["optimizer_steps"] for row in job["result"]["results"]},
                           epochs={str(row["seed"]):row["epoch"] for row in job["result"]["results"]},
                           qualification=job["result"]["passed_validation"],checkpoint_hashes=job["sha256"])


def tick(state,cfg,launch,observe,persist,quota):
    request = cfg["two_hour_campaign"]
    status = state.get("two_hour_campaign")
    if requested(state,cfg):
        if not time_available(request["validation_cutoff"],1800):
            state["two_hour_campaign"]=dict(request,stage="blocked",kaggle_status="cutoff",optimizer_steps=None)
            persist(state,"Record campaign time gate before GPU reservation")
            return
        state.update(armed=True,phase="campaign",reason="New FMA training inputs with frozen validation and test")
        status=state["two_hour_campaign"]=dict(request,stage="preflight",kaggle_status="not_submitted",optimizer_steps=None)
        state["quota_seconds"]=quota()
        persist(state,"Record the single bounded campaign and verified free quota")
    if repairable(state,cfg):
        state.update(blocked=False,armed=True,reason="Reconcile the completed GPU notebook without resubmitting")
        persist(state,"Recover verification for the existing GPU notebook")
    if not status or status["id"]!=request["id"] or not state["armed"]:
        return
    for slot in ("expansion","parallel"):
        if state.get(slot):
            observe(state,cfg,slot)
            if state.get(slot):
                return
    outputs=[job for job in state["jobs"].values() if job["spec"].get("campaign_id")==request["id"]]
    data=next((job for job in outputs if job["spec"]["kind"]=="prepare"),None)
    if data is None:
        if time_available(request["validation_cutoff"],1800):
            launch(state,cfg,prep_spec(state,cfg),"expansion")
            return
        reason="GPU preparation cutoff reached"
    elif not any(job["spec"]["kind"]=="multitask" for job in outputs):
        from campaign_multitask_plan import training_spec
        spec=training_spec(state,cfg,data)
        if spec:
            launch(state,cfg,spec,"parallel")
            return
        reason="Additional licensed corpus or remaining validation window is insufficient"
    else:
        result=next(job["result"] for job in outputs if job["spec"]["kind"]=="multitask")
        reason=("Candidate eligible for one sealed evaluation" if result["passed_validation"]
                else "Validation gate rejected candidate; approved model retained")
    status.update(stage="finished",kaggle_status="complete" if outputs else "not_submitted",decision=reason)
    state.update(armed=False,phase="complete",reason=reason)
    persist(state,"Record bounded campaign decision")
