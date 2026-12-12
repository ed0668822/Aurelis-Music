# ASI05–ASI08 — isolated conventional infrastructure

Baseline: f19e1275d6eeb8b185b7725e62200bebe65743f8; restoration branch backup/asi-phase-b-f19e127.
Phase B modifies only stream-intelligence and this document. No app wiring, central engine, ONNX assets, real providers, network, training or telemetry changes.

- ASI05: typed request, candidate, outcome, failure, provider lifecycle and explicit access-policy interface. A returned candidate is NOT proof of authorization, actual recording identity or decoded audio. Identity fields are checked for consistency only. Authorization must be established by a trusted integration; default deny.
- ASI06: immutable deterministic provider registry, disabled by default, unique IDs, service-scoped eligibility, exclusive lifecycle lock per entry. No provider implementations shipped.
- ASI07: conventional sequential ranking by explicit priority, no alternate service and no fallback on access denial, authentication, restrictions, rate limiting, no connection, unavailable recording or unclassified errors. Retry-After is propagated, not circumvented. Persistent service-level backoff and detailed 22-code classifier are phase C work. This is not yet production integration.
- ASI08: per-instance semaphore (1–3 requests), per-entry lifecycle mutex, max attempts, per-attempt and total timeouts, caller cancellation propagation, bounded cleanup and quarantine on failed cleanup. Timeouts are cooperative; blocking native calls cannot be preempted, cleanup can extend the wall-clock deadline, and Android CPU/RAM measurement and ResourceGovernor are later tasks. A single shared orchestrator per runtime will be required for global limits.
- Diagnostics contain only provider ID, elapsed time and typed reason; no URLs or track IDs. Tests use synthetic fixtures and no network.

Validation: run :stream-intelligence:test via existing ASI isolated module workflow. No claims of runtime or CI success until results are available.
