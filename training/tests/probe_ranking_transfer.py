"""Verify score preservation when a warm checkpoint expands the hidden layer."""
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
from unittest.mock import patch

import numpy as np
import torch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"models"))
from ranking import Ranker, warm_start, compare
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"kaggle"))
from ranking_probe import probe
from ranking_refine import run_seed


def main():
    torch.manual_seed(2601)
    parent = Ranker(2,"balanced").eval()
    expanded = Ranker(3,"balanced",896).eval()
    compact = Ranker(3,"balanced",256).eval()
    embeddings = torch.randn(16,256,dtype=torch.float32)
    with TemporaryDirectory() as directory:
        checkpoint = Path(directory)/"checkpoint.pt"
        torch.save(dict(generation=dict(method="balanced",seed=2601),
                        tags=["ambient","rock"],best=dict(state=parent.state_dict())),checkpoint)
        with patch("ranking.input_hash",return_value=checkpoint):
            warm_start(expanded,["rock","jazz","ambient"],2601,"tested by the caller")
            warm_start(compact,["rock","jazz","ambient"],2601,"tested by the caller")
    with torch.inference_mode():
        expected_logits,expected_vectors = parent(embeddings)
        logits,vectors = expanded(embeddings)
    torch.testing.assert_close(logits[:,[2,0]],expected_logits,atol=1e-6,rtol=1e-5)
    torch.testing.assert_close(vectors,expected_vectors,atol=1e-6,rtol=1e-5)
    with torch.inference_mode():
        compact_logits,compact_vectors = compact(embeddings)
    torch.testing.assert_close(compact_logits[:,[2,0]],expected_logits,atol=1e-6,rtol=1e-5)
    torch.testing.assert_close(compact_vectors,expected_vectors,atol=1e-6,rtol=1e-5)

    # Execute the full real-input preflight route on synthetic FP32 features,
    # using an actual serialized parent and all three partitions. The test
    # fold is never passed to compare or the training loss.
    vectors = np.random.default_rng(2601).normal(size=(48,256)).astype(np.float32)
    labels = np.eye(2,dtype=np.float32)[np.arange(48)%2]
    artists = np.arange(48,dtype=np.int64)
    groups = dict(train=np.arange(32),validation=np.arange(32,40),test=np.arange(40,48))
    tags = ["ambient","rock"]
    spec = dict(seed=2601,target=48,width=256,method="balanced",warm_sha="synthetic")
    with TemporaryDirectory() as directory:
        checkpoint = Path(directory)/"checkpoint.pt"
        torch.save(dict(generation=dict(method="balanced",seed=2601),
                        tags=tags,best=dict(state=parent.state_dict())),checkpoint)
        with patch("ranking_probe.data",return_value=(vectors,labels,artists,groups,tags)), \
                patch("ranking.input_hash",return_value=checkpoint):
            result = probe(spec)
    assert result == dict(seed=2601,passed=True,stage="complete",tracks=48), result
    normalized = torch.nn.functional.normalize(torch.from_numpy(vectors[32:40]),dim=1).numpy()
    metrics = compare(normalized,normalized,labels[32:40],artists[32:40])
    assert metrics["delta_ndcg10"] == 0.0
    assert metrics["fold_tracks"] == 8
    assert metrics["queries"] == 8
    import os
    with TemporaryDirectory() as directory:
        checkpoint = Path(directory)/"parent.pt"
        torch.save(dict(generation=dict(method="balanced",seed=2601),
                        tags=tags,best=dict(state=parent.state_dict())),checkpoint)
        original = checkpoint.read_bytes()
        cwd = Path.cwd()
        try:
            os.chdir(directory)
            with patch("ranking_refine.input_hash",return_value=checkpoint), patch("ranking.input_hash",return_value=checkpoint):
                result = run_seed(dict(target=48,epochs=12,learning_rate=.00003,data_sha="fixture"),
                    dict(seed=2601,warm_sha="fixture"),(vectors,labels,artists,groups,tags))
            assert result["optimizer_steps"] == 12
            assert result["history"][0]["epoch"] == 0
            assert result["candidate_vs_parent"]["fold_tracks"] == 8
            assert checkpoint.read_bytes() == original
            with patch("ranking_refine.input_hash",return_value=checkpoint), patch("ranking.input_hash",return_value=checkpoint):
                intensive = run_seed(dict(target=48,epochs=3,learning_rate=.0001,data_sha="fixture",strategy="anchored-contrastive"),
                    dict(seed=2601,warm_sha="fixture"),(vectors,labels,artists,groups,tags))
            with patch("ranking_refine.input_hash",return_value=checkpoint), patch("ranking.input_hash",return_value=checkpoint):
                # The small synthetic corpus must still execute real optimizer steps.
                fixture = torch.load(checkpoint, weights_only=True)
                fixture["generation"]["data_sha"] = "fixture"
                torch.save(fixture, checkpoint)
                bounded = run_seed(dict(target=48,epochs=12,learning_rate=.00003,data_sha="fixture",strategy="anchored-contrastive",continuation=True,finalization=True,maximum_recall_loss=.01),
                    dict(seed=2601,warm_sha="fixture",approved_sha="fixture"),(vectors,labels,artists,groups,tags))
                assert 4 <= bounded["epoch"] <= 12
                assert bounded["optimizer_steps"] == bounded["epoch"]
                assert len(bounded["history"]) == bounded["epoch"] + 1
                checkpoint.write_bytes(original)
            assert intensive["optimizer_steps"] == 3
            assert intensive["history"][0]["epoch"] == 0
            assert checkpoint.read_bytes() == original
        finally:
            os.chdir(cwd)


if __name__=="__main__":
    main()
