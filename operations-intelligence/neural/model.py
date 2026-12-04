"""Aurelis Operations Intelligence Beta: untrained FP64 architecture only."""
import json
import sys
import torch
from torch import nn

FEATURES, HIDDEN, LATENT, GRU_HIDDEN, OUTPUTS = 40, 64, 16, 46, 6
PARAMETERS = 19_778

class OperationsNet(nn.Module):
    def __init__(self):
        super().__init__()
        self.encoder1 = nn.Linear(FEATURES, HIDDEN, dtype=torch.float64)
        self.encoder2 = nn.Linear(HIDDEN, LATENT, dtype=torch.float64)
        self.decoder1 = nn.Linear(LATENT, HIDDEN, dtype=torch.float64)
        self.decoder2 = nn.Linear(HIDDEN, FEATURES, dtype=torch.float64)
        self.gru = nn.GRU(FEATURES, GRU_HIDDEN, batch_first=True, dtype=torch.float64)
        self.head = nn.Linear(GRU_HIDDEN, OUTPUTS, dtype=torch.float64)

    def reconstruct(self, x):
        z = self.encoder2(torch.relu(self.encoder1(x)))
        return self.decoder2(torch.relu(self.decoder1(z)))

    def predict(self, x, h=None):
        y, h = self.gru(x, h)
        return self.head(y[:, -1, :]), h

    def parameter_manifest(self):
        groups = {"autoencoder": 0, "gru": 0, "head": 0}
        for name, p in self.named_parameters():
            assert p.dtype == torch.float64
            groups["gru" if name.startswith("gru.") else "head" if name.startswith("head.") else "autoencoder"] += p.numel()
        assert groups == {"autoencoder": 7352, "gru": 12144, "head": 282}
        assert sum(groups.values()) == PARAMETERS
        return groups

def write_fixture(path):
    # Synthetic deterministic parameters; never a candidate or production model.
    torch.set_num_threads(1)
    torch.set_num_interop_threads(1)
    model = OperationsNet().eval()
    with torch.no_grad():
        for i, (_, p) in enumerate(model.named_parameters()):
            p.copy_((torch.sin(torch.arange(p.numel(), dtype=torch.float64) * 0.137 + i) * 0.085).reshape(p.shape))
        x = (torch.cos(torch.arange(3 * FEATURES, dtype=torch.float64) * 0.073) * 0.7).reshape(1, 3, FEATURES)
        h = (torch.sin(torch.arange(GRU_HIDDEN, dtype=torch.float64) * 0.12) * 0.2).reshape(1, 1, GRU_HIDDEN)
        pred, state = model.predict(x, h)
        recon = model.reconstruct(x[:, -1, :])
        assert pred.dtype == state.dtype == recon.dtype == torch.float64
        data = {"architectureVersion": 1, "precision": "FP64", "kind": "synthetic_fixture", "parameterCount": PARAMETERS,
                "groups": model.parameter_manifest(),
                "weights": {k: v.reshape(-1).tolist() for k, v in model.state_dict().items()},
                "sequence": x[0].tolist(), "initialHidden": h[0, 0].tolist(),
                "reconstruction": recon[0].tolist(), "prediction": pred[0].tolist(), "hidden": state[0, 0].tolist()}
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, allow_nan=False, separators=(",", ":"))

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: python model.py fixture.json")
    write_fixture(sys.argv[1])
