# Intensive ASI training campaign

Main only, baseline 240a69060be4e181ea62fcf9f5080dd81a694ae1. No central AI or Kaggle changes. Production training is blocked by the absence of a reviewed real operational dataset. No synthetic records are relabeled measured.

The intensive campaign searches 3 learning rates (0.001, 0.0003, 0.0001) across 3 seeds each, max 100 epochs per run and early stop 10, at most 900 epochs. Select LR by mean validation loss then seed by validation loss. Evaluate the selected checkpoint once on test data. Report per-output errors and historical predictive baseline; these are not counterfactual routing comparisons. FP32 19,288 parameters unchanged. No model approval, app wiring or publication.

The push workflow runs synthetic numerical smoke tests including actual gradient updates and transient ONNX export/parity on three seeds; no synthetic checkpoint is retained. The manual main-only training job requires a reviewed artifact named asi-reviewed-observations containing reviewed.jsonl and a reviewer-provided digest. The schema and digest gates remain mandatory. Data authenticity, consent, labeling and provider coverage must be reviewed independently; artifact presence is not proof of authorization. The candidate artifact is unapproved and never deployed automatically. CI CPU only; no paid runners requested (account quota must be checked separately).

For production: collect genuine pre-attempt features and measured post-attempt labels from authorized provider backends, group/split without leakage, review and submit the artifact. Existing diagnosis counters are insufficient. Validate actual provider routing against deterministic/contextual baselines, then physical ARM64 and explicit approval.
