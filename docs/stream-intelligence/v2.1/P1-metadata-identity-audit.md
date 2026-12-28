# P1 · Auditoría de identidad por metadatos

Rama: `feat/si-v21-p1-metadata-identity` (apilada sobre `feat/si-v21-p0-voice-loss-baseline`).  
Estado: **Implementado detrás de flag apagado por defecto (`p1StrictMetadataIdentity = false`) · pendiente de revisión**.

## 1. Hallazgos en el código auditado

| Componente | Comportamiento actual | Brecha detectada |
| --- | --- | --- |
| `shared/.../TrackMatcher.kt` | `remaster`, `remastered`, `explicit` y `clean` están en `NOISE_WORDS` / `ALBUM_NOISE_WORDS` (líneas 997–1008). | Si no viene `isExplicit`, se pierden marcadores textuales de remasterización y versión censurada/limpia. |
| `shared/.../TrackMatcher.kt` | `best(...)` devuelve `ranked(...).firstOrNull()` (líneas 137–138). | Los empates de puntuación en la cima se deciden por el orden del proveedor externo en lugar de vetarse. |
| `shared/.../TrackMatcher.kt` | `Target.isrc` existe (línea 58), pero `score(...)` nunca lo evalúa. | No veta contradicciones de ISRC cuando ambas partes lo aportan. |
| `shared/.../TrackMatcher.kt` | `CREDITS_DISAGREE` (líneas 288–290) admite artistas distintos si la duración coincide a ±1 s. | Riesgo de sustitución equivocada si dos grabaciones distintas comparten título y duración exacta. |
| `shared/.../TrackVerifier.kt` | Verifica `sharesArtist(...)` y `NO_VOCAL_MARKERS` en una sola dirección. | No veta vocal cuando se pidió instrumental, ni `live`, `remaster`, `clean/explicit`, ISRC ni ID de catálogo. |
| `app/.../SourceResolver.kt` | `matchAndStream(...)` solo aplica `hasConflictingAlbums` a `SourceKind.JIOSAAVN` (retirado) y omite `TrackVerifier` en YouTube. | No existe una auditoría unificada de ID de catálogo, ISRC y empates sin solución para los demás proveedores. |

## 2. Integración real y reversible en `SourceResolver` (flag apagado por defecto)

- `shared/src/commonMain/kotlin/com/music/aurelis/data/model/Models.kt`: campo opcional `isrc: String? = null` (retrocompatible, sin tocar BD local ni Replay).
- `shared/src/jvmSharedMain/kotlin/com/music/aurelis/data/sources/TrackMatcher.kt`: propaga `song.isrc` en `targetOf(song)`.
- `app/src/main/java/com/music/aurelis/data/sources/MusicSource.kt`: campo opcional `returnedCatalogId: String? = null` en `SourceStream`.
- `shared/src/jvmSharedMain/kotlin/com/music/aurelis/data/sources/MetadataIdentityAudit.kt`:
  - `CatalogIdCheck.matches(requestedId, returnedId)`: contrasta ID solicitado vs devuelto.
  - `IdentityRejectionCode.INSUFFICIENT_METADATA`: veta artista ausente, duración ausente, `target` sin metadatos mínimos o confirmación de ID ausente cuando se exige.
  - Marcadores ampliados vocal/instrumental/karaoke/stems/acapella y CJK (`カラオケ`, `インスト`, `カバー`, `歌ってみた`, `翻唱`, `커버`, `ライブ`, `现场`, `라이브`).
  - `selectStrict(...)`: puntúa y veta empates sin solución (`AmbiguousTie` / `AMBIGUOUS_ALBUM`).
- `app/src/main/java/com/music/aurelis/data/sources/SourceResolver.kt` (siempre detrás de `V21FeatureFlags.isP1StrictMetadataIdentityEnabled()`, **`false` por defecto**):
  - `matchAndStream(...)`: ejecuta `MetadataIdentityAuditor.selectStrict(...)` **antes de abrir `stream()`**; veta insuficientes, contradicciones y empates (devolviendo `null` de inmediato ante `AmbiguousTie`/`AMBIGUOUS_ALBUM` para conservar la grabación original).
  - `streamBest(...)`: veta discrepancias de `SourceStream.returnedCatalogId` frente a `trackId` y derivas de `opened.durationSec`.
  - `resolve(...)` (camino pinned): veta discrepancia de `returnedCatalogId`.
  - `resolveSongFromActiveSources(...)`: usa `MetadataIdentityAuditor.selectStrict(...)`.
  - Helper `auditStrictCandidate(...)` para auditoría directa.
  - Con el flag en `false` (default), **no cambia ninguna conducta en producción**.

## 3. Cobertura de pruebas

- `shared/src/jvmTest/kotlin/com/music/aurelis/data/sources/MetadataIdentityAuditTest.kt`:
  - Positivo vocal, instrumental solicitada (bidireccional), karaoke mal rotulado (incluidos CJK/acapella/stems), directo, remaster, censurada/explícita, ISRC, ID de catálogo, metadatos insuficientes y veto de empates (`0` sustituciones equivocadas).
- `app/src/test/java/com/music/aurelis/P1MetadataIdentityIntegrationTest.kt`:
  - Pruebas de integración reales sobre `SourceResolver.bestAcross(...)` que fallan si se ignora el veto: flag apagado intacto, metadatos insuficientes (artista/duración ausentes), artista/edición/ISRC/ID de catálogo contradictorios, karaoke/instrumental bidireccional, empate ambiguo, cancelación de corrutinas (`CancellationException`), aislamiento de errores (`IOException`) y determinismo en 16 llamadas concurrentes (`Dispatchers.Default`).
- Validación de compilación/pruebas de contrato en `arm64-v8a` y `armeabi-v7a`.

## 4. Reversión

Mantener `p1StrictMetadataIdentity = false` (valor por defecto) o revertir el PR. No requiere migraciones ni cambios en BD local, Replay, ranking o UI.

## 5. Pendiente

- Auditoría independiente de Codex.
- Validar sobre la muestra real de 30 pistas de referencia de P0 antes de considerar activar el flag.
- Android CI permanece sin ejecutar hasta autorización expresa.
