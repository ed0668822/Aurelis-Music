# Home Discovery Edition — P1–P6

Baseline: 1132266d04c443af49ce3ccb7d56746d13f9ac3c. The Android Home reuses the
existing provider feed, local library, player callbacks, Replay summary and
Aurelis Intelligence policy. No Room schema, history data, playback engines,
backup, provider configuration or workflow changes.

## Default flow
Quick picks → Speed dial → private Listen together → real chart tracks →
related artists → personal mixes → moods → releases → daily discovery →
Replay → authentic recently played → remaining unique provider shelves.

No community playlists or public room discovery are introduced. A missing
section is omitted rather than fabricated. Private room access delegates to
the existing AppRoute.ListenTogether (invitation/code flow).

## Dependency map
- MainActivity.kt: only wires existing local songs, privacy/visibility switches
  and the private route into CompactHomeScreen.
- CompactHomeScreen.kt: editorial section assembly, current playback actions,
  provider charts/releases, saved layout, loading/empty/offline rendering.
- HomeDiscoveryContent.kt: original wide editorial artwork, original Song
  identity for Speed Dial, bounded deterministic daily selection, deduplication
  and local-only filtering when offline.
- HomeLayout.kt + HomeLayoutDialog.kt: semantic keys for new sections; preserve
  older saved keys/order, derive a presentation-only migration and never write
  a layout on startup.
- AurelisDiscovery, Aui2SurfaceCoordinator and IntelligenceFeedRanker remain
  the existing ranking sources. Effective AI policy is global AND Home, and
  online only when enabled and connected. ARM32 keeps its existing AI gate.
- Strings have default English, Spanish and existing locale counterparts.

## Validation contract
Use only the existing Android workflow and the existing checks; verify exact
commit and all five jobs, signed independent ARM64 and ARM32 Release APKs, and
existing Debug/B13/audio checks. Check visibility, existing customized layouts,
offline without feed cache, local queue identity, day turnover, selected chip,
AI opt-out, Replay and private Listen Together routes at runtime. This document
describes implementation scope, not a claim that device or CI checks passed.
