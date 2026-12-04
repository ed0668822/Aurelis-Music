# Intensive ASI training campaign

Main only, baseline 240a69060be4e181ea62fcf9f5080dd81a694ae1. No central AI or Kaggle changes. Production training is blocked by the absence of a reviewed real operational dataset. No synthetic records are relabeled measured.

The intensive campaign searches 3 learning rates (0.001, 0.0003, 0.0001) across 3 seeds each, max 100 epochs per measured run and early stop 10. With both initialization modes, at most 1,800 measured epochs plus 120 synthetic warm-start epochs. Select LR by mean validation loss then seed by validation loss. Evaluate the selected checkpoint once on test data. Report per-output errors and historical predictive baseline; these are not counterfactual routing comparisons. FP32 19,288 parameters unchanged. No model approval, app wiring or publication.

The push workflow runs synthetic numerical smoke tests including actual gradient updates and transient ONNX export/parity on three seeds; no synthetic checkpoint is retained. The manual main-only training job requires a reviewed artifact named asi-reviewed-observations containing reviewed.jsonl and a reviewer-provided digest. The schema and digest gates remain mandatory. Data authenticity, consent, labeling and provider coverage must be reviewed independently; artifact presence is not proof of authorization. The candidate artifact is unapproved and never deployed automatically. CI CPU only; no paid runners requested (account quota must be checked separately).

For production: collect genuine pre-attempt features and measured post-attempt labels from authorized provider backends, group/split without leakage, review and submit the artifact. Existing diagnosis counters are insufficient. Validate actual provider routing against deterministic/contextual baselines, then physical ARM64 and explicit approval.


## Local observation pilot

Enable the observation pilot explicitly in ASI Activity on a test device. An adapter can supply a draft only after independent authorization for the exact provider and version. Production registrations remain empty. The app records coarse normalized measurements and opaque pilot recording, session and day aliases. A successful audio draft requires decoder and identity evidence and advancing audio. It never uploads drafts. The Android document picker exports only after a request from the operator.

The reviewer must verify source licenses, consent, real outcomes, approval to distribute the anonymized dataset publicly, and grouped splits. `review_capture.py` accepts the draft files and an external review JSON with `dataset_publication_approved`, `authorized_providers` (ID to version), `reviewed_draft_sha256`, and `split_by_observation`. It validates the feature contract and existing measured dataset gates before producing `reviewed.jsonl`. Keep recordings, raw logs, credentials and preferences off GitHub.

The manual training workflow compares measured-only training and synthetic initialization followed by measured-only fitting. It evaluates the selected checkpoint once on measured held-out data against the historical prediction baseline and the bundled experimental model. The release still requires actual routing results against the conventional selector, Android ARM64 validation and separate explicit authorization. A completed numerical workflow does not approve a provider or checkpoint.

## R09–R10 completion boundary

The Android self-test runs four controlled FP32 probes twice on a one-thread ONNX CPU session. This checks finite outputs, output bounds and repeatability, not provider effectiveness. The manual training job additionally rejects multi-provider or unattributed rows and requires the same cohort of at least two reviewed providers across train, validation and test. The manifest reports per-provider held-out predictive metrics for the selected candidate and both predictive baselines. It explicitly records that real comparative routing has not been evaluated. No production approval follows from these checks.

Status: the training pipeline is prepared, but final training is blocked until the independent reviewer supplies at least 10,000 genuine authorized observations with the required coverage and SHA-256. No provider trial or production authorization is granted by this change. The experimental checkpoint and central model weights remain unchanged. Only GitHub Actions runs tests and compilation; no paid runner is requested. Physical ARM64 and a real comparative routing trial remain mandatory.
