# Aurelis Intelligence: local decisions

These rules run in code, not in a chatbot prompt. The user's choices and the
feature's normal fallback always take precedence over a learned preference.

| Feature | Instruction | Boundary |
| --- | --- | --- |
| Inicio | Recommend positively supported tracks and add variety among close matches. Exclude explicit dislikes from personalized genre mixes. | Never label an ordinary fallback as learned. Keep existing online opt-in. |
| Explorar | Rank only matched genres with evidence, and cap votes per artist so one big discography cannot dominate. | No invented genres, substring guesses, or new metadata requests. Retain normal Explore when no learned genre matches. |
| AutoPlay | Rotate through bounded windows of the local library; keep room for recently added songs, the seed artist and playlist tracks. | Check permission and presence. Score only a bounded pool and never reorder the listener's queue. |
| AutoMix | Apply a bounded fader adjustment when the planner approves a beat-locked, low-vocal-conflict blend. Apply less as beat confidence falls or voices overlap. | Do not change cue, tempo, timing, phase, filters or the chosen next track. If uncertain, use the planner's original envelope. |
| Letras | Compare enabled sources already running. Favor reliable timing and trustworthy exact-recording matches; give better timing a bounded grace period. | Manual choices and synced embedded lyrics take precedence. Do not activate sources automatically or invent timestamps. |

The preference and acoustic models fit on one low-priority worker, not in
the recommendation request. Reads use the last compatible model, or existing
signals until it is ready. Clearing or pausing the profile invalidates old
weights; a completed fit cannot publish across that boundary. Power-save,
low-memory or severe thermal status can suppress new fitted-model work.

This release does not add a new timbre/instrument encoder, any paid server,
a language model, or a policy that changes permissions or shares listening data.

## CPU workers and model-size target

Aurelis Intelligence runs its CPU scoring on at most six background worker
threads per process. The roles are learning, recommendations (including
Inicio, Explorar and Biblioteca), AutoPlay scoring, AutoMix preparation and
cached acoustic features, lyric timing validation, and lyric provider
selection. One task runs per role at a time. Normal streaming requests,
decoding, current ONNX analyzers and realtime playback stay outside this pool.
No worker enables new network sources or replaces user preferences. The
provider worker chooses only among the lyric sources already enabled.

The future audio encoder target is approximately **15 million parameters in
FP32**. This is a design target, not the active preference model. FP32 weights
at that size take about 60 MB (57.2 MiB), before tensors and runtime memory.
The small preference model stays local and is trained separately. A larger
encoder must pass checks for model/data distribution rights, ranking quality,
cold start, latency, peak memory, thermal behavior and playback stability
before shipping. Benchmark available execution providers per device, with a
CPU fallback. A new encoder cannot fetch audio from additional providers
without separate authorization and integration.
