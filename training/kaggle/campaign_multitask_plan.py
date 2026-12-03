"""Freeze new-data training from the last verified same-seed weights."""
from two_hour_campaign import time_available


def training_spec(state,cfg,data):
    request=cfg["two_hour_campaign"]
    result=data["result"]
    old=state["jobs"][request["parent"]]
    if (result["tracks"]-result["cached_tracks"]<12 or
        result["artist_split"]["validation"]!=old["result"]["artist_split"]["validation"] or
        result["artist_split"]["test"]!=old["result"]["artist_split"]["test"] or
        not time_available(request["validation_cutoff"],1050)):
        return None
    warm=state["jobs"][request["warm"]]
    selected=[state["jobs"][key] for key in state["acceleration_plan"]["selected"]]
    trials=[dict(seed=row["spec"]["seed"],approved_sha=row["sha256"]["checkpoint.pt"],
                 warm_sha=warm["sha256"][f'checkpoint-{row["spec"]["seed"]}.pt']) for row in selected]
    return dict(kind="multitask",purpose="campaign-similarity-genre",campaign_id=request["id"],device="cpu",
                target=result["tracks"],warm_target=old["result"]["tracks"],
                data_sha=data["sha256"]["features.npz"],epochs=60,deadline=request["validation_cutoff"],
                trials=trials,sources=list(dict.fromkeys([data["ref"],warm["ref"],*[row["ref"] for row in selected]])))
