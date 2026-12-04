# ASI29–ASI36 — local learning and integration boundaries

Baseline a8e0a9d57f9ac0ccd6e50664d43429f2019562bd. Main only; central AI code, weights, ONNX sessions and playback behavior are unchanged.

H:
- ASI29: bounded private binary experience store, versioned format, 10,000 records and 5,000,000 bytes maximum, atomic replacement and fsync, no content/account/URL identifiers. One owner; IO dispatcher; corrupt files fail closed. No automatic migration.
- ASI30: contextual bandit (network/request/provider version), deterministic default with optional bounded UCB exploration strictly within externally eligible arms. No neural weight updates.
- ASI31: computed per-context attempts, confirmation, stability and latency; terminal feedback once per attempt, excludes cancellation and non-attributable errors. No live data until real provider binding exists.
- ASI32: confirmed reset of ASI's two files only, not central data. UI control later phase J. Circuit-breaker runtime remains process-local; service-wide retry-limit persistence not implemented. Experience persistence is separate from health deadlines.

I:
- ASI33: typed transient status bridge, disabled until explicitly validated; no core imports or mutable shared state.
- ASI34: advisory AutoMix strategy chooses conventional playback unless the next resource has verified readiness.
- ASI35: AutoPlay availability and preload gates, never change musical order/preferences.
- ASI36: ASI-only advisory admission control; 1–3 tasks, one neural and one learning admission at a time; thermal/memory/battery/underrun pressure gates. Thresholds are preliminary, not measured; cooperative permit release, no forced preemption or central thread changes.
- These are integration contracts, not live call-site wiring: provider authorization and identity, confirmed real playback, approved ONNX, Android metrics and safe bridge binding are not yet available. No new network requests, app initialization, feature activation or training. Phase I remains partial; do not claim AutoMix/AutoPlay are actually controlled by ASI.
- Seven synthetic JVM tests exercise isolation, persistence, feedback, scoring, stale events and resource admission. Physical ARM64 validation and real data remain pending.
