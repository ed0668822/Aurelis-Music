# Replay / Biblioteca — mapa de dependencias de la rama

Rama: `feat/discovery-replay-queue`. Base auditada: `3d38f42748203304b49cbad72cc0c0f6795e6e81`.
Este suplemento no sustituye el catálogo global de `feat/ai-dependency-map`; esa rama no se modifica.

## Rutas y contratos reales

Rutas fuente relativas a `app/src/main/java/com/music/aurelis/`, salvo recursos y pruebas.

| Punto de entrada | Usa / depende de | Alcance y regresiones |
|---|---|---|
| `MainActivity.kt` | `ui/navigation/AppNavigator.kt`, `ui/replay/v2/ReplayRoute.kt`, `rememberReplayEntrySummary` | Abre Replay con sección/período y oculta chrome exterior; no se altera. |
| `ui/screens/CompactLibraryScreen.kt` | `ReplayPremiumCards.kt`, `ReplaySummary` | Carrusel compacto antes de fijados/categorías; conserva descargas y listas. |
| `ui/replay/v2/ReplayEntrySummary.kt` | `data/stats/ListeningStats.kt` | Lectura ligera, año con fallback histórico; sin migraciones ni escrituras de estadísticas. |
| `ui/replay/v2/ReplayPremiumCards.kt` | `ReplaySnapshot.kt`, `ReplaySummary`, `design/ArtworkPaletteResolver.kt`, `story/scenes/ReplayFormatters.kt` | Tarjetas por portada y duración registrada; Top 0 provisional, recurso `values/replay_rank_placeholder.xml`, sin API global. |
| `ui/replay/v2/ReplayRoute.kt` | `navigation/ReplayViewModel.kt`, `dashboard/ReplayDashboard.kt`, `story/ReplayStoryScreen.kt`, `export/ReplayShareScreen.kt` | Orquesta navegación, paleta, modo inmersivo y restauración; no toca fondo del reproductor principal. |
| `ui/replay/v2/dashboard/ReplayDashboard.kt` | `ReplayPremiumCards.kt`, `data/ReplayPeriodSpec.kt`, `dashboard/ReplayDashboardSections.kt` | Selección de período, reproducción desde inicio por StartStory, canciones/artistas/álbumes. |
| `ui/replay/v2/navigation/ReplayViewModel.kt` | `ReplayUiState.kt`, `ReplayContinuityStore.kt`, `data/ReplayDataEngine.kt`, `story/ReplayStoryEngine.kt`, `motion/ReplaySceneClock.kt` | Reducer serializado; StartStory reinicia solo el período cargado. CloseDashboard conserva continuidad. |
| `ui/replay/v2/data/ReplayDataEngine.kt` | `ReplayFactsRepository.kt`, `ReplayPeriodSpec.kt`, `ReplaySnapshot.kt`, `data/stats/ReplayStatsAggregation.kt` | Fuente de hechos y cobertura; datos locales intactos. |
| `ui/replay/v2/story/ReplayStoryScreen.kt` | `SceneSpec.kt`, `motion/ReplaySceneClock.kt`, `story/scenes/ReplaySceneContent.kt`, `story/scenes/ReplayIntroAndSummaryScenes.kt` | Mantiene diseños, haptics y escenas. Final: espera 60 s tras aterrizar; pausa/gestos/exportación cancelan temporizador; salida al resumen. |
| `ui/replay/v2/export/ReplayShareScreen.kt` | `ReplayExportEngine.kt`, `ReplayExportWorker.kt`, `render/ReplayRenderPlan.kt` | Exportación existente; los 60 s no se incorporan al video. |
| `ui/replay/v2/audio/ReplayAudioController.kt` | `ReplayClipPlanner.kt`, `ReplayBestParts.kt` | Audio y ciclo de vida existentes; no se cambia AutoMix ni el reproductor. |

## Validación y protección

- `ReplayViewModelAndNavigationTest.kt`, `ReplaySceneClockTest.kt`, `ReplayStoryEngineTest.kt`, `ReplayAcceptanceAndRegressionTest.kt`, `ReplayDesignAndPaletteTest.kt` (bajo `app/src/test/java/com/music/aurelis/ui/replay/v2/`).
- `ListeningStatsReplayPeriodsTest.kt` (bajo `app/src/test/java/com/music/aurelis/data/stats/`) protege ventanas y conteos.
- `.github/workflows/android.yml` ejecuta Debug ARM64, ambas Release firmadas, B13 y Android 15 en una sola ejecución.
- No tocar esquemas/migraciones de base de datos, escuchas existentes, AutoMix, fondo del reproductor ni servicio global de ranking.
- La ficha Notion Replay debe enlazar este suplemento y el SHA de validación; no sustituir su catálogo global.
