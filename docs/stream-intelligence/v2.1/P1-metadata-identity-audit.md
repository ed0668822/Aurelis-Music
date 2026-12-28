# P1 · Auditoría de identidad por metadatos

Rama: `feat/si-v21-p1-metadata-identity` (apilada sobre `feat/si-v21-p0-voice-loss-baseline`).  
Estado: **Implementado detrás de flag apagado por defecto (`p1StrictMetadataIdentity = false`) · pendiente de revisión independiente**.

## 1. Hallazgos en el código auditado

| Componente | Comportamiento previo | Brecha detectada |
| --- | --- | --- |
| `shared/.../TrackMatcher.kt` | `remaster`, `remastered`, `explicit` y `clean` están en `NOISE_WORDS` / `ALBUM_NOISE_WORDS`. | Si no viene `isExplicit`, se pierden marcadores textuales de remasterización y versión censurada/limpia. |
| `shared/.../TrackMatcher.kt` | `best(...)` devuelve `ranked(...).firstOrNull()`. | Los empates de puntuación en la cima se deciden por el orden del proveedor externo en lugar de vetarse. |
| `shared/.../TrackMatcher.kt` | `Target.isrc` existe, pero `score(...)` nunca lo evalúa. | No veta contradicciones de ISRC cuando ambas partes lo aportan. |
| `shared/.../TrackMatcher.kt` | `CREDITS_DISAGREE` admite artistas distintos si la duración coincide a ±1 s. | Riesgo de sustitución equivocada si dos grabaciones distintas comparten título y duración exacta. |
| `shared/.../TrackVerifier.kt` | Verifica `sharesArtist(...)` y `NO_VOCAL_MARKERS` en una sola dirección. | No veta vocal cuando se pidió instrumental, ni `live`, `remaster`, `clean/explicit`, ISRC ni ID de catálogo. |
| `app/.../SourceResolver.kt` | `streamBest(...)` y `resolve(...)` usaban `CatalogIdCheck.matches(...) == false`. | Cuando `returnedCatalogId` era `null` o en blanco, `null == false` evaluaba a `false` y aceptaba identidades no confirmadas. |

## 2. Auditoría proveedor por proveedor (sin confundir ID solicitado con ID confirmado)

> [!IMPORTANT]
> Ningún proveedor copia el `trackId` de entrada en `SourceStream.returnedCatalogId`. Solo se informa `returnedCatalogId` cuando la respuesta real del servidor lo devuelve explícitamente. Con `p1StrictMetadataIdentity = true`, cualquier flujo sin confirmación o con ID distinto es **vetado (fail-closed)** para conservar la grabación original.

| Proveedor (`MusicSource`) | `Song.isrc` en `search()` | `returnedCatalogId` en `stream()` | Evidencia en el código y conducta con P1 activo |
| --- | --- | --- | --- |
| `AddonSource` (`/search`, `/stream/{id}`) | Sí, si el JSON incluye `isrc` | Solo si `/stream` devuelve `id`, `trackId` o `track.id` (no vacío). `fromRow()` lo deja en `null`. | Nunca eco del `trackId` solicitado. Si el addon omite el ID en `/stream`, P1 veta el flujo y conserva el original. |
| `ModuleSource` (`searchTracks`, `getTrackStreamUrl`) | Sí, si el JSON incluye `isrc` | Solo si el payload devuelve `track.id`, `trackId` o `id` (prefijado con `<moduleId>::`). | Nunca eco del `upstreamId` solicitado. Si el módulo omite el ID, P1 veta y conserva el original. |
| `AudiusSource` | Sí, si el JSON de Audius incluye `isrc` | `null` (sin payload de confirmación) | `AudiusService.streamUrl(trackId)` construye la URL localmente con el ID solicitado; no existe confirmación del servidor → P1 veta en modo estricto. |
| `OpenSubsonicSource` | `null` | `null` (sin payload de confirmación) | `OpenSubsonicService.streamUrl(...)` construye la URL localmente; no confirma identidad en la apertura del flujo → P1 veta en modo estricto. |
| `JellyfinSource` | `null` | `null` (sin payload de confirmación) | `JellyfinService.streamSpec(...)` construye la URL desde `trackId` / caché de búsqueda; no confirma en el stream → P1 veta en modo estricto. |
| `InternetArchiveSource` | `null` | `null` (sin payload de confirmación) | `fetchFiles(trackId)` devuelve lista de archivos (`ArchiveFilesResponse.result`) sin ID de grabación confirmado en el stream → P1 veta en modo estricto. |
| `SoundCloudSource` (`NewPipeMediaBridge`) | `null` | `null` (sin payload de confirmación) | `NewPipeMediaBridge.resolveStream(...)` resuelve desde `trackUrl` de entrada sin comparar contra un ID canónico independiente del stream → P1 veta en modo estricto. |
| `BandcampSource` (`NewPipeMediaBridge`) | `null` | `null` (sin payload de confirmación) | Igual que `SoundCloudSource`: sin ID confirmado en respuesta → P1 veta en modo estricto. |
| `YouTubeSource` (`innertube/StreamResolver`) | `null` | `null` (sin payload de confirmación) | `StreamResolver.resolve(trackId)` devuelve solo la URL de audio (`String`), sin devolver el `videoDetails.videoId` confirmado → P1 veta sustituciones en modo estricto hasta exponer confirmación real. |
| `RadioBrowserSource` | N/A | N/A (`supportsTrackMatching = false`) | Radio en directo; no participa en sustitución de pistas bajo demanda. |
| `JioSaavnSource` | Retirado | Retirado | Excluido de `BUILT_IN_KINDS`, `OPT_IN_BUILT_IN_KINDS` y `sourcesForInit(...)`. No reactivado. |

## 3. Integración real y reversible en `SourceResolver` (flag apagado por defecto)

- `shared/src/jvmSharedMain/kotlin/com/music/aurelis/data/sources/MetadataIdentityAudit.kt`:
  - Nuevo código `IdentityRejectionCode.CATALOG_ID_UNCONFIRMED`.
  - `CatalogIdCheck.isConfirmedMatch(requestedId, returnedId)`: fail-closed (`true` únicamente si ambos IDs están presentes, no en blanco y coinciden exactamente).
  - `MetadataIdentityAuditor.evaluate(...)`: cuando `requireCatalogIdConfirmation = true`, rechaza `CATALOG_ID_UNCONFIRMED` ante `returnedCatalogId` ausente/en blanco **o** `requestedCatalogId` ausente/en blanco; rechaza además `candidate.videoId` en blanco como `INSUFFICIENT_METADATA`.
- `app/src/main/java/com/music/aurelis/data/sources/SourceResolver.kt` (siempre detrás de `V21FeatureFlags.isP1StrictMetadataIdentityEnabled()`, **`false` por defecto**):
  - `streamBest(...)`: cambia `CatalogIdCheck.matches(...) == false` a `!CatalogIdCheck.isConfirmedMatch(trackId, opened.returnedCatalogId)` — veta `null`, blanco y discrepancia.
  - `resolve(...)` / `resolveAgainstSources(...)` (camino pinned): cambia a `!CatalogIdCheck.isConfirmedMatch(trackId, opened.returnedCatalogId)` — veta flujos fijados sin confirmación o con ID contradictorio, y solo acepta un fallback confirmado.
  - `resolveSongFromActiveSources(...)` / `resolveSongFromSources(...)`: aplica `MetadataIdentityAuditor.selectStrict(...)`.
  - `matchAndStream(...)`: ejecuta `MetadataIdentityAuditor.selectStrict(...)` antes de abrir `stream()` y veta metadatos insuficientes, contradicciones y empates (`AmbiguousTie` / `AMBIGUOUS_ALBUM`).
  - `auditStrictCandidate(...)`: `requireCatalogIdConfirmation` por defecto vale `requestedCatalogId != null`.
  - Con el flag en `false` (default), **el comportamiento heredado permanece 100 % intacto**.

## 4. Cobertura de pruebas

- `shared/src/jvmTest/kotlin/com/music/aurelis/data/sources/MetadataIdentityAuditTest.kt`:
  - Positivo vocal, instrumental bidireccional, karaoke/CJK/acapella/stems, directo, remaster, censurada/explícita, ISRC, ID de catálogo, `CATALOG_ID_UNCONFIRMED` para `null`/blanco/ausente, `CatalogIdCheck.isConfirmedMatch`, `candidate.videoId` en blanco, metadatos insuficientes y empates.
- `app/src/test/java/com/music/aurelis/P1MetadataIdentityIntegrationTest.kt`:
  - `bestAcross` veta `returnedCatalogId = null`, `"   "`, `"different-99"` y `candidate.videoId = "   "`.
  - `resolveAgainstSources` (camino pinned) veta `null`, blanco y mismatch, y solo admite fallback confirmado.
  - `resolveSongFromSources` veta contradicciones/empates bajo P1 y respeta legacy con flags apagados.
  - Parseo JSON real de `AddonStream`, `AddonTrack`, `ModuleStreamResponse`, `ModuleSearchResult` y `AudiusTrack`: confirma que solo se exponen IDs/ISRC presentes en el payload real.
  - Cancelación (`CancellationException`), aislamiento de errores (`IOException`), determinismo concurrente (16 corrutinas en `Dispatchers.Default`) y verificación con todos los flags en `false`.

## 5. Reversión

Mantener `p1StrictMetadataIdentity = false` (valor por defecto) o revertir el PR. No requiere migraciones ni cambios en BD local, Replay, ranking, UI, Media3 ni firma.

## 6. Pendiente

- Auditoría independiente de Codex.
- Validar sobre la muestra real de 30 pistas de referencia de P0 (y confirmar qué proveedores reales en producción devuelven `id`/`trackId` en `/stream`) antes de considerar activar `p1StrictMetadataIdentity`.
- Android CI permanece sin ejecutar hasta autorización expresa.
