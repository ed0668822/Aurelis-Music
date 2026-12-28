# P0 · Plantilla de presupuestos y muestra de 30 pistas de referencia

Estado: **PARCIAL — SOLO TAMAÑO DE APK MEDIDO (artefactos CI `52250214609`); MÉTRICAS DE DISPOSITIVO PENDIENTES**.  
Los coeficientes de esta tabla son los valores **propuestos para revisión** en el plan V2.1. Solo las dos filas de tamaño de APK contienen mediciones reales; **no se ha calculado ni inventado ningún presupuesto de dispositivo**.

> [!IMPORTANT]
> **Automatización reproducible:** [`tools/stream-intelligence/p0-benchmarks/p0_measure.py`](../../../tools/stream-intelligence/p0-benchmarks/p0_measure.py) ([README](../../../tools/stream-intelligence/p0-benchmarks/README.md)).  
> **Limitaciones del entorno de ejecución:** `p0-environment-check.json` registra `status: BLOCKED_NO_DEVICE` (`0` dispositivos/emuladores ADB conectados y `/dev/kvm` ausente en esta VM).  
> **Salidas generadas con datos reales:** [`p0-measured-apk-baseline.json`](p0-measured-apk-baseline.json) · [`p0-environment-check.json`](p0-environment-check.json) · [`p0-budgets-computed.json`](p0-budgets-computed.json) (`overall_conformity: INCOMPLETE_PENDING_DEVICE_MEASUREMENTS`).  
> No declarar conformidad global ni activar P2 en producción hasta congelar en dispositivo real las métricas pendientes.

## 1. Presupuestos por dispositivo y red (3 rondas comparables × 30 pistas)

Separar arranques en **frío** y **caliente**. Para cada indicador, `B` es la **mediana** de las tres rondas.

- Dispositivo / SoC / RAM: `PENDIENTE`
- Red (Wi-Fi / móvil + operador/condición): `PENDIENTE`
- Compilación base (`main` SHA): `acc5921cf4b8259b8d75a31a51d1675da3cd8f8e` (ejecución oficial [`52250214609`](https://github.com/ed0668822/Aurelis-Music/actions/runs/52250214609), `5/5` trabajos satisfactorios)

| Indicador | Unidad | Arranque | Ronda 1 | Ronda 2 | Ronda 3 | Mediana `B` | Variabilidad | Coeficiente propuesto | Límite numérico congelado | Método de medición |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Primer audio p50 | ms | Frío | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | `p0_measure.py device --mode cold` |
| Primer audio p50 | ms | Caliente | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | `p0_measure.py device --mode warm` |
| Primer audio p95 | ms | Frío | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | `p0_measure.py device --mode cold` |
| Primer audio p95 | ms | Caliente | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | `p0_measure.py device --mode warm` |
| CPU | ms / min | Mixto / separado | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | `p0_measure.py device` (`/proc/<pid>/stat`) |
| Energía | mWh / 30 min | Mixto / separado | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | `p0_measure.py device` (solo teléfono físico) |
| Memoria PSS máxima | MiB | Frío / caliente | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `B + 10 MiB` | PENDIENTE | `p0_measure.py device` (`dumpsys meminfo`) |
| Tamaño APK (`arm64-v8a`) | bytes / MiB | N/A | `130.396.456` (`124,3558 MiB`) | N/A | N/A | `130.396.456` | `0` (artefacto único) | ≤ `1,03 × B` | `134.308.349` bytes | `p0_measure.py apk --gh-run-id 52250214609` (ZIP de GitHub Actions) |
| Tamaño APK (`armeabi-v7a`) | bytes / MiB | N/A | `110.651.386` (`105,5254 MiB`) | N/A | N/A | `110.651.386` | `0` (artefacto único) | ≤ `1,03 × B` | `113.970.927` bytes | `p0_measure.py apk --gh-run-id 52250214609` (ZIP de GitHub Actions) |
| Datos móviles por pista | KiB / MiB | Comparable | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,02 × B` | PENDIENTE | `p0_measure.py device --network-type mobile` |
| Observador P2 · solicitudes propias | count | N/A | `0` (invariante) | `0` (invariante) | `0` (invariante) | `0` | `0` | **Exactamente `0`** | **`0` solicitudes** | Reconfirmación en dispositivo pendiente |
| Observador P2 · bytes de red propios | bytes | N/A | `0` (invariante) | `0` (invariante) | `0` (invariante) | `0` | `0` | **Exactamente `0`** | **`0` bytes** | Reconfirmación en dispositivo pendiente |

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
