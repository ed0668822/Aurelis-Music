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

## 2. Solución reversible añadida en P1

- `shared/src/jvmSharedMain/kotlin/com/music/aurelis/data/sources/MetadataIdentityAudit.kt`:
  - `CatalogIdCheck.matches(requestedId, returnedId)`: contrasta el ID solicitado con el devuelto dentro de cada catálogo.
  - `MetadataIdentityAuditor.evaluate(...)`: contrasta ID de catálogo, título base (con soporte Hepburn/traducción), artistas (sin override por duración sola), vocal vs instrumental en ambas direcciones, karaoke mal rotulado (en título, álbum o artista), directo (`live`/`en vivo`/`concert`/`unplugged`), remasterización, versión censurada/limpia vs explícita (bandera + texto), marcadores de versión, ISRC (si ambos lados lo aportan) y duración estricta.
  - `MetadataIdentityAuditor.selectStrict(...)`: puntúa todos los candidatos válidos y **veta empates sin solución** (`IdentityVerdict.AmbiguousTie` / `IdentityRejectionCode.AMBIGUOUS_ALBUM`).
- `app/src/main/java/com/music/aurelis/data/sources/SourceResolver.kt`:
  - Helper interno `auditStrictCandidate(...)` conectado a `V21FeatureFlags.isP1StrictMetadataIdentityEnabled()`.
  - Con el flag en `false` (por defecto), **el flujo actual en producción no cambia en absoluto**.

## 3. Cobertura de pruebas

- `shared/src/jvmTest/kotlin/com/music/aurelis/data/sources/MetadataIdentityAuditTest.kt`:
  - Positivo vocal legítimo.
  - Instrumental solicitada (acepta instrumental, rechaza vocal).
  - Karaoke mal rotulado (en álbum, artista o título).
  - Directo (`live` / `en vivo`) vs estudio.
  - Remasterización vs edición estándar.
  - Versión censurada/limpia vs explícita (bandera y marcadores textuales).
  - Contradicción de ISRC y refuerzo cuando coincide.
  - Discrepancia de ID solicitado vs devuelto dentro del mismo catálogo.
  - Empates sin solución vetados (`AmbiguousTie` y `AMBIGUOUS_ALBUM`).
  - Matriz agregada exigiendo **0 sustituciones equivocadas** y midiendo rechazos de coincidencias legítimas (0 en la matriz sintética).
- `app/src/test/java/com/music/aurelis/P1MetadataIdentityIntegrationTest.kt`:
  - Verifica que `SourceResolver.auditStrictCandidate(...)` permanece inactivo cuando el flag P1 está apagado (`false`) y aplica el veto estricto cuando se activa en pruebas.

## 4. Reversión

Mantener `p1StrictMetadataIdentity = false` (valor por defecto) o revertir este PR. No requiere migraciones ni cambios en datos locales.

## 5. Pendiente

- Ejecutar la validación sobre la muestra real de 30 pistas de referencia (cuando el propietario complete la tabla de P0) y revisar el informe antes de considerar activar el flag.
