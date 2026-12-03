"""Lightweight launch gates for independently validated campaign work."""
from datetime import datetime, timedelta

from campaign_policy import completed


def review_blocked(cfg, kind, now, timeout):
    if kind not in {"trial","batch","context","prepare","recover","probe","refine"} or not cfg.get("review_window"):
        return False
    window = cfg["review_window"]
    start,end = (datetime.fromisoformat(window[key].replace("Z","+00:00")) for key in ("starts","ends"))
    return now < end and now + timedelta(seconds=timeout) >= start


def context_job(state,cfg):
    if (not cfg.get("context") or not state.get("acceleration_plan") or state.get("context")
        or state.get("context_failure")):
        return None
    plan = state["acceleration_plan"]
    data = state["jobs"][plan["base"]]
    approved = completed(state,"final",purpose="balanced-base")
    if not approved or not approved[0]["result"].get("passed"):
        return None
    champion = max((state["jobs"][key] for key in plan["selected"]),key=lambda row:row["result"]["ndcg10"])
    initial = completed(state,"context",purpose="genre-context")
    experiment = dict(kind="context", purpose="genre-context", target=data["result"]["tracks"],
                      data_sha=data["sha256"]["features.npz"],reference_sha=champion["sha256"]["checkpoint.pt"],
                      sources=[data["ref"],champion["ref"]],seeds=cfg["seeds"],work_seconds=600)
    if not initial:
        return experiment
    if initial[0]["result"].get("passed") or completed(state,"context",purpose="genre-context-expanded"):
        return None
    settings = cfg.get("acceleration")
    if not settings:
        return None
    shards = completed(state,"prepare",purpose="fresh-expansion")
    usable = [shard for shard in shards if usable_expansion(shard["result"],settings)]
    if not usable:
        return None
    expanded = max(usable,key=lambda shard:shard["result"]["tracks"])
    return dict(experiment,purpose="genre-context-expanded",target=expanded["result"]["tracks"],
                reference_data_sha=experiment["data_sha"],data_sha=expanded["sha256"]["features.npz"],
                sources=[expanded["ref"],champion["ref"]])


def usable_expansion(result,settings):
    if result.get("ready") and result["tracks"] == settings["next"]:
        return True
    if result.get("time_limited") or "minimum_verified_tracks" not in settings:
        return False
    groups=result.get("distinct_artists",{})
    minimum=settings["minimum_holdout_artists"]
    return (result["tracks"]-result.get("archived_tracks",0)>=settings["minimum_verified_tracks"]
            and all(groups.get(role,0)>=minimum for role in ("train","validation","test")))


def resume_exhausted_catalog(state,cfg):
    key=cfg.get("catalog_recovery")
    if (not key or state.get("catalog_recovered") or state.get("armed") or state.get("blocked")
        or state.get("phase")!="complete" or not state.get("acceleration_plan")):
        return False
    job=state["jobs"].get(key)
    return bool(job and usable_expansion(job["result"],cfg["acceleration"]))


def finished_campaign_context(state,cfg):
    return (state.get("phase") == "complete" and not state.get("blocked") and not state.get("armed")
            and state.get("reason") != "Paused by maintainer" and context_job(state,cfg) is not None)
