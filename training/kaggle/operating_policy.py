"""Lightweight launch gates for independently validated campaign work."""
from datetime import datetime, timedelta

from campaign_policy import completed


def review_blocked(cfg, kind, now, timeout):
    if kind not in {"trial","batch","context","prepare","recover"} or not cfg.get("review_window"):
        return False
    window = cfg["review_window"]
    start,end = (datetime.fromisoformat(window[key].replace("Z","+00:00")) for key in ("starts","ends"))
    return now < end and now + timedelta(seconds=timeout) >= start


def context_job(state,cfg):
    if (not cfg.get("context") or not state.get("acceleration_plan") or state.get("context")
        or state.get("context_failure") or completed(state,"context")):
        return None
    plan = state["acceleration_plan"]
    data = state["jobs"][plan["base"]]
    approved = completed(state,"final",purpose="balanced-base")
    if not approved or not approved[0]["result"].get("passed"):
        return None
    champion = max((state["jobs"][key] for key in plan["selected"]),key=lambda row:row["result"]["ndcg10"])
    return dict(kind="context", purpose="genre-context", target=data["result"]["tracks"],
                data_sha=data["sha256"]["features.npz"],reference_sha=champion["sha256"]["checkpoint.pt"],
                sources=[data["ref"],champion["ref"]],seeds=cfg["seeds"],work_seconds=600)
