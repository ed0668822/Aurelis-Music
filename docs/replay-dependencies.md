# Replay inmersivo · fix/replay-card-visual-refresh · base bf8c127

P0–P1 · MainActivity → ReplayRoute → ReplayDashboard → StartStory → ReplayStoryScreen. Selector y Ver Replay en el panel. Centro muestra herramientas durante 3,2 s, laterales navegan, deslizar abajo regresa al período. TalkBack conserva controles.

P2 · ReplayFactsRepository.sourceMetric calcula fuentes sobre pistas clasificadas. La escucha total puede incluir tiempo adicional. ReplayChartsAndJourneyScenes redondea por complemento y declara la diferencia. ReplayTimeAndActivityScenes usa el intervalo de hora pico. ReplayStoryEngine omite actividad diaria y reserva personalidad cuando hay evidencia.

P3–P4 · ReplaySceneContent usa paleta, escena, hora y movimiento reducido. ReplaySpotlightScenes presenta hasta cinco puestos desde 3,6 s en pasos de 1,2 s. ReplayScenePrimitives ajusta URLs compatibles. Tiempo, actividad, evolución, fuentes, introducción y cierre comparten el reloj visual.

P5 · ReplayRoute → planSceneClips → ReplayBestParts → ReplayBestPart.clipSeekMs → ReplayAudioController.playStory. Tres ExoPlayer aislados, dos precargas sujetas a política, espera READY e isPlaying, fundido de 600 ms y alternativas del período. Mantener solo detiene ReplaySceneClock. Pausa explícita, exportación y segundo plano detienen audio. MainActivity solo reanuda el elemento pausado por Replay si sigue seleccionado.

P6 · ReplayAIIntegration mantiene arquetipos locales, ReplayIntroAndSummaryScenes muestra perfil con tres señales, listas y acciones finales durante 60 s. Exportación de vídeo independiente, sin cambiar el renderizador ni el esquema local.

P7 · Android unificado, dos ABI. Verificar físicamente transiciones con red lenta, pulsación larga, auriculares, retorno, accesibilidad y títulos largos. No se garantiza sonido sin fuente autorizada y reproducible. La selección musical usa picos, letras sincronizadas o estimación, no detección de BPM en tiempo real.

## Referencia histórica anterior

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

 ## Replay cinematográfico P2–P7

 - ReplayStoryEngine prioriza minutos y artista cuando existen ambos. ReplayTimeline define conteo, cambio a lista, intervalos de audio y progresión de las máscaras. ReplaySceneClock controla la velocidad de lectura sin cambiar el tono de la música. La pausa manual y la pulsación larga mantienen contratos separados.
 - ReplayStoryScreen y ReplayExportWorker usan ReplayCurtain. La pantalla usa Compose y el MP4 combina el PNG por escena con CanvasOverlay. ReplayFrameRenderer dibuja el contador, listas y gráficos. Los diseños de ambos motores siguen siendo independientes. El PNG permanece estático.
 - ReplayShareScreen prepara únicamente intervalos adicionales de canciones locales disponibles para el Top 5. ReplayExportAudioMixer conserva el inicio y duración de cada escena y omite los intervalos ausentes. Con títulos ocultos no se añaden intervalos de la lista.
 - ReplayDashboard conserva el selector temporal, las tarjetas y los módulos de Inicio. Al cambiar la cabecera debe actualizarse indexOfSection.
 - LocalReplayRank requiere una respuesta validada vinculada a cuenta, firma, período y corte. Sin proveedor aprobado permanece vacío. Nunca simular posiciones. Ningún despliegue del ranking forma parte de esta rama.
 - Pruebas JVM de referencia en ReplayTimelineTest, ReplaySceneClockTest, ReplayStoryEngineTest, ReplayExportAudioMixerTest y ReplayGlobalRankTest. Pendiente verificar en teléfono la navegación rápida, títulos largos, memoria, sincronía y fotogramas MP4.
 