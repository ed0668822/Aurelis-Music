# P0 · Plantilla de presupuestos y muestra de 30 pistas de referencia

Estado: **PARCIAL — APK FIRMADAS REALES MEDIDAS (CI `52250214609`, `archive: false`); PRESUPUESTOS NO CONGELADOS (`budgets_frozen: false`) Y MÉTRICAS DE DISPOSITIVO PENDIENTES**.  
Los coeficientes de esta tabla son los valores **propuestos para revisión** en el plan V2.1. Solo las dos filas de tamaño de APK contienen mediciones reales verificadas; **no se ha congelado ningún límite (`frozen_limit: null` en todas las métricas) ni se ha inventado ningún dato de dispositivo**.

> [!IMPORTANT]
> **Automatización reproducible y no destructiva:** [`tools/stream-intelligence/p0-benchmarks/p0_measure.py`](../../../tools/stream-intelligence/p0-benchmarks/p0_measure.py) ([README](../../../tools/stream-intelligence/p0-benchmarks/README.md)) · plantilla de manifiesto [`sample-30-tracks-manifest.template.json`](../../../tools/stream-intelligence/p0-benchmarks/sample-30-tracks-manifest.template.json).  
> **Limitaciones del entorno de ejecución:** [`p0-environment-check.json`](p0-environment-check.json) registra `status: BLOCKED_NO_DEVICE` (`0` dispositivos/emuladores ADB conectados y `/dev/kvm` ausente en esta VM).  
> **Salidas generadas con datos reales:** [`p0-measured-apk-baseline.json`](p0-measured-apk-baseline.json) · [`p0-environment-check.json`](p0-environment-check.json) · [`p0-budgets-computed.json`](p0-budgets-computed.json) (`budgets_frozen: false`, `overall_conformity: INCOMPLETE_NOT_FROZEN`).  
> **Nota sobre los artefactos de CI (`52250214609`):** `.github/workflows/android.yml` sube cada APK firmada con `actions/upload-artifact@v7` y `archive: false`. `p0_measure.py apk` descargó en un directorio temporal (eliminado al salir) los bytes crudos vía `gh api`, verificó `AndroidManifest.xml`, `aapt2 dump badging` (`com.music.aurelis`, `versionName=2.2`, `versionCode=1318`, ABI exacta) y `apksigner verify` (esquema v2 válido), confirmando que `130.396.456` y `110.651.386` bytes son los **archivos APK firmados reales** y no contenedores ZIP externos.

## 1. Presupuestos por dispositivo y red (3 rondas comparables × 30 pistas verificadas)

Separar estrictamente arranques en **frío** (`rounds_cold`) y **caliente** (`rounds_warm`). Ninguna ronda entra al cálculo si no verifica **30 reproducciones reales** (`VALID_30_PLAYBACKS`). Sin `logcat -c`, sin `dumpsys batterystats --reset` y sin `pm clear`. Para cada indicador, `B` es la **mediana** de las tres rondas.

- Compilación base (`git_sha`): `acc5921cf4b8259b8d75a31a51d1675da3cd8f8e` (ejecución oficial [`52250214609`](https://github.com/ed0668822/Aurelis-Music/actions/runs/52250214609), `5/5` trabajos satisfactorios)
- Versión verificada en APK: `versionName=2.2`, `versionCode=1318`
- Dispositivo / SoC / Android / ABI: `PENDIENTE` (`device_model: null`, `android_version: null`, `abi: null`)
- Red (Wi-Fi / móvil + operador/condición): `PENDIENTE`

| Indicador | Unidad | Arranque | Ronda 1 | Ronda 2 | Ronda 3 | Mediana `B` | Variabilidad | Coeficiente propuesto | Referencia provisional | Límite congelado (`frozen_limit`) | Método de medición |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Primer audio p50 | ms | Frío | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | `null` | `null` (PENDIENTE) | `p0_measure.py device --mode cold/both` |
| Primer audio p50 | ms | Caliente | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | `null` | `null` (PENDIENTE) | `p0_measure.py device --mode warm/both` |
| Primer audio p95 | ms | Frío | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | `null` | `null` (PENDIENTE) | `p0_measure.py device --mode cold/both` |
| Primer audio p95 | ms | Caliente | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | `null` | `null` (PENDIENTE) | `p0_measure.py device --mode warm/both` |
| CPU | ms / min | Separado | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | `null` | `null` (PENDIENTE) | `p0_measure.py device` (`/proc/<pid>/stat`) |
| Energía | mWh / 30 min | Separado | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | `null` | `null` (PENDIENTE) | Delta `batterystats` + `voltage` (sin cargador, solo teléfono físico) |
| Memoria PSS máxima | MiB | Separado | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `B + 10 MiB` | `null` | `null` (PENDIENTE) | `p0_measure.py device` (`dumpsys meminfo`) |
| Tamaño APK (`arm64-v8a`) | bytes / MiB | N/A | `130.396.456` (`124,3558 MiB`) | N/A | N/A | `130.396.456` | `0` (artefacto único) | ≤ `1,03 × B` | `134.308.349` bytes | **`null` (NO congelado)** | APK firmada real (`archive: false`), `apksigner` ✓, `sha256: 2d4172c5...35c9` |
| Tamaño APK (`armeabi-v7a`) | bytes / MiB | N/A | `110.651.386` (`105,5254 MiB`) | N/A | N/A | `110.651.386` | `0` (artefacto único) | ≤ `1,03 × B` | `113.970.927` bytes | **`null` (NO congelado)** | APK firmada real (`archive: false`), `apksigner` ✓, `sha256: 422bea97...c223` |
| Datos móviles por pista | bytes / pista | Comparable | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,02 × B` | `null` | `null` (PENDIENTE) | `p0_measure.py device --network-type mobile` |
| Observador P2 · solicitudes propias | count | N/A | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | Invariante contrato: **`0`** | `0` | **`null` (PENDIENTE)** | Reconfirmación en dispositivo pendiente |
| Observador P2 · bytes de red propios | bytes | N/A | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | Invariante contrato: **`0`** | `0` | **`null` (PENDIENTE)** | Reconfirmación en dispositivo pendiente |

SHA-256 completos verificados en [`p0-measured-apk-baseline.json`](p0-measured-apk-baseline.json):
- `Aurelis Music V2.2_arm64-v8a.apk`: `2d4172c54d1de2b68a60d5639b9bf582964d5fcb269ac354944cc7767bdd35c9`
- `Aurelis Music V2.2_armeabi-v7a.apk`: `422bea97f71c0e9a5dad127198a6c7ff524c12f8e99bf8b9f67c462b2bf9c223`

## 2. Plantilla de muestra inicial de 30 pistas (D19, D37, D46)

Composición exigida por el plan V2.1: 5 internacionales, 5 latinas, 5 japonesas, 5 con instrumentales, 4 ediciones alternativas, 3 colaboraciones y 3 fallos conocidos. **Si faltan casos reales, dejar la plaza como `PENDIENTE`.**

| # | Categoría | ID autorizado | Título | Artista | Edición / notas | Duración (s) | Estado |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | Internacional | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 2 | Internacional | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 3 | Internacional | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 4 | Internacional | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 5 | Internacional | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 6 | Latina | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 7 | Latina | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 8 | Latina | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 9 | Latina | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 10 | Latina | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 11 | Japonesa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 12 | Japonesa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 13 | Japonesa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 14 | Japonesa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 15 | Japonesa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 16 | Con instrumental | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 17 | Con instrumental | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 18 | Con instrumental | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 19 | Con instrumental | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 20 | Con instrumental | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 21 | Edición alternativa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 22 | Edición alternativa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 23 | Edición alternativa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 24 | Edición alternativa | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 25 | Colaboración | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 26 | Colaboración | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 27 | Colaboración | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 28 | Fallo conocido | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 29 | Fallo conocido | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |
| 30 | Fallo conocido | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE |

## 3. Nota sobre escalado de muestra (no ejecutar automáticamente)

- 30 pistas: detección inicial.
- 100 pistas: comparación funcional.
- Hasta 300 pistas: ampliación de evidencia (reservar muestra independiente si se ajustaron reglas).
- 1.000 pistas: solo si una pregunta pendiente lo justifica y el ensayo está automatizado.
