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

Aurelis Intelligence runs its CPU scoring on at most eight background worker
threads per process. The independent roles are learning, recommendations,
AutoPlay scoring, AutoMix profile preparation, lyric timing validation, lyric
provider selection, library/Explore ranking, and cached acoustic features.
One task runs per role at a time. Normal streaming requests, decoding, current
ONNX analyzers and the realtime playback path are not moved into this pool.
No worker enables new network sources or replaces user preferences. The
provider worker chooses only among the lyric sources already enabled.

A future pretrained audio encoder around 20 million parameters is a target,
not the active preference model. At that size, raw weights are about 80 MB
in FP32, 40 MB in FP16 or 20 MB in INT8, excluding tensors and runtime memory.
Keep the small personal model local; only ship a larger encoder after checking
training/data and distribution rights, ranking quality, cold start, latency,
peak memory, thermal behavior and playback stability. Validate INT8 against
an FP32 baseline. Benchmark execution providers per device before selecting
one automatically; retain the existing CPU path if an accelerated option
fails to initialize or is slower. A new encoder cannot fetch audio from
additional providers without separate authorization and integration.
