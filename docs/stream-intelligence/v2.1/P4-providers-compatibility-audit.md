# P4 · Auditoría de proveedores y compatibilidad

Rama: `feat/si-v21-p4-providers-compatibility` (apilada sobre `feat/si-v21-p3-recovery-cache-continuity`).  
Estado: **Auditoría y arneses externos listos · sin cambios de dependencias en la APK · pendiente de revisión y mediciones comparativas**.

## 1. Versiones fijadas en `app/build.gradle.kts`

| Dependencia | Versión fijada en Gradle | Estado / nota de compatibilidad |
| --- | --- | --- |
| `com.github.MetrolistGroup.innertubex:innertubex-android` | `v0.14.0` | Extractor primario actual (Ktor `3.5.2`, kotlinx.serialization `1.11.0`, QuickJS `1.0.14`). |
| `com.github.TeamNewPipe:NewPipeExtractor` | `v0.26.3` (reempaquetado sin `Utils.class`) | Fijado a propósito en `v0.26.3` (nota en Gradle: `v0.26.4` fallaba al analizar funciones de desofuscación). Evaluar `v0.27.2` frente a `v0.26.3` antes de actualizar (D27). |
| `com.github.TeamNewPipe:nanojson` | `e9d656ddb49a412a5a0a5d5ef20ca7ef09549996` | Transitiva manual de NewPipeExtractor (`isTransitive = false`). |
| `org.jsoup:jsoup` | `1.22.2` | Transitiva manual de NewPipeExtractor. |
| `com.google.protobuf:protobuf-javalite` | `4.35.0` | Transitiva manual de NewPipeExtractor. |
| `org.mozilla:rhino` / `rhino-engine` | `1.8.1` | Transitiva manual de NewPipeExtractor. |
| `io.github.dokar3:quickjs-kt-android` | `1.0.14` | VM JS para módulos de fuentes (misma versión que InnerTubeX). |
| `androidx.media3:*` | `1.11.0` | **Protegido — sin cambios** en este plan. |
| `com.microsoft.onnxruntime:onnxruntime-android` | `1.28.0` | Runtime compartido AutoMix/AUI 2.0 (bloqueado a `arm64-v8a` para IA). |

> **Importante:** en esta fase no se actualizó ninguna dependencia en Gradle ni se consultaron registros externos desde el runner. La comparación contra publicaciones vigentes (incluido `NewPipeExtractor v0.27.2`) queda documentada para ejecutarse antes de abrir cualquier actualización.

## 2. Auditoría de la exclusión `stripNewPipeExtractorUtils`

- En `app/build.gradle.kts` (líneas 421–439):
  - `newPipeExtractorRaw` resuelve `NewPipeExtractor:v0.26.3` con `isTransitive = false`.
  - La tarea `stripNewPipeExtractorUtils` excluye `org/schabi/newpipe/extractor/utils/Utils.class` y `Utils$*.class`.
- En `app/src/main/java/org/schabi/newpipe/extractor/utils/Utils.java`:
  - Copia vendored literal de `NewPipeExtractor v0.26.3` (`GPL-3.0-or-later`), modificada **solo en dos métodos**: `encodeUrlUtf8` y `decodeUrlUtf8`.
  - Riesgo al actualizar (p. ej. a `v0.27.2`):
    1. En compilaciones Release (`prodRelease`), D8 rechaza tipos duplicados si se elimina la tarea de stripping.
    2. Cualquier cambio upstream en `Utils.java` fuera de `encodeUrlUtf8`/`decodeUrlUtf8` puede provocar incompatibilidades de API o regresiones silenciosas en `arm64-v8a` y `armeabi-v7a` si no se vuelve a sincronizar el archivo vendored.
    3. Al cambiar de versión hay que re-derivar la lista de dependencias transitivas manuales (`./gradlew :app:dependencies --configuration prodReleaseRuntimeClasspath`).

## 3. Licencias y cumplimiento

- Proyecto Aurelis Stream Intelligence: `LGPL-3.0-or-later`.
- `NewPipeExtractor` / `Utils.java`: `GPL-3.0-or-later` (ya presente en el repositorio; revisar compatibilidad al distribuir).
- Sin DRM, sin elusión de pagos, sin credenciales ajenas y sin ejecución dinámica de código remoto (D21).
- `yt-dlp` permanece **estrictamente fuera de la APK** (D01).
- `YouTube.js` permanece en un experimento aislado **fuera de la APK** (D29).

## 4. Criterios de puerta (`ProviderCompatibilityGate`)

`ProviderCompatibilityGate` (`:stream-intelligence`) aplica de forma determinista:
- Actividad en los últimos **90 días** (D20).
- Licencia compatible con distribución (`Apache-2.0`, `MIT`, `BSD-2-Clause`, `BSD-3-Clause`, `LGPL-3.0-or-later`, `GPL-3.0-or-later` sujeto a revisión).
- Cero ejecución dinámica de código remoto (D21).
- Cero elusión de restricciones de acceso / DRM / pagos.
- Compatibilidad verificada con **`arm64-v8a` y `armeabi-v7a`** (D36).
- Delta de tamaño de APK dentro del presupuesto `≤ 1,03 × B` (D31) — **sin inventar `B`**.
- Mejora medida demostrada (cobertura o recuperación adicional > 0) (D28).

## 5. Herramientas experimentales aisladas (fuera de la APK)

- `tools/stream-intelligence/p4-youtubejs-experiment/`: plantilla Node.js (`probe-template.mjs`) + README. No modifica `app/build.gradle.kts`.
- `tools/stream-intelligence/p4-ytdlp-reference/`: arnés Python (`reference_runner.py`) + README. Solo referencia externa.

## 6. Reversión y pendiente

- Reversión: eliminar este PR o ignorar las carpetas experimentales; ninguna dependencia ni archivo de producción cambia.
- Pendiente: completar mediciones comparativas reales (cobertura, recuperación adicional, tamaño, CPU, RAM, batería y datos) sobre la muestra de 30/100/300 pistas antes de aprobar cualquier actualización de proveedor o dependencia.
