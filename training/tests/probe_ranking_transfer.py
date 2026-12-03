"""Verify score preservation when a warm checkpoint expands the hidden layer."""
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
from unittest.mock import patch

import torch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"models"))
from ranking import Ranker, warm_start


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


if __name__=="__main__":
    main()
