# P0 · Plantilla de presupuestos y muestra de 30 pistas de referencia

Estado: **PENDIENTE DE MEDICIÓN EN TELÉFONO DEL PROPIETARIO**.  
Los coeficientes de esta tabla son únicamente los valores **propuestos para revisión** en el plan V2.1; **no sustituyen mediciones reales**.

> [!IMPORTANT]
> No inventar pistas reales, mediciones ni límites numéricos. No declarar conformidad de presupuestos ni activar P2 en producción hasta congelar los valores medidos `B` en el acta de P0.

## 1. Presupuestos por dispositivo y red (3 rondas comparables × 30 pistas)

Separar arranques en **frío** y **caliente**. Para cada indicador, `B` es la **mediana** de las tres rondas.

- Dispositivo / SoC / RAM: `PENDIENTE`
- Red (Wi-Fi / móvil + operador/condición): `PENDIENTE`
- Compilación base (`main` SHA): `acc5921cf4b8259b8d75a31a51d1675da3cd8f8e` (o la instalada al medir)

| Indicador | Unidad | Arranque | Ronda 1 | Ronda 2 | Ronda 3 | Mediana `B` | Variabilidad | Coeficiente propuesto | Límite numérico congelado | Método de medición |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Primer audio p50 | ms | Frío | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | PENDIENTE |
| Primer audio p50 | ms | Caliente | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | PENDIENTE |
| Primer audio p95 | ms | Frío | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | PENDIENTE |
| Primer audio p95 | ms | Caliente | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | PENDIENTE |
| CPU | ms / min | Mixto / separado | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | PENDIENTE |
| Energía | mWh / 30 min | Mixto / separado | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,05 × B` | PENDIENTE | PENDIENTE |
| Memoria PSS máxima | MiB | Frío / caliente | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `B + 10 MiB` | PENDIENTE | PENDIENTE |
| Tamaño APK (`arm64-v8a`) | bytes / MiB | N/A | PENDIENTE | N/A | N/A | PENDIENTE | N/A | ≤ `1,03 × B` | PENDIENTE | Artefacto CI Release |
| Tamaño APK (`armeabi-v7a`) | bytes / MiB | N/A | PENDIENTE | N/A | N/A | PENDIENTE | N/A | ≤ `1,03 × B` | PENDIENTE | Artefacto CI Release |
| Datos móviles por pista | KiB / MiB | Comparable | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | PENDIENTE | ≤ `1,02 × B` | PENDIENTE | PENDIENTE |
| Observador P2 · solicitudes propias | count | N/A | `0` (invariante) | `0` (invariante) | `0` (invariante) | `0` | `0` | **Exactamente `0`** | **`0` solicitudes** | Comparación con/sin observador |
| Observador P2 · bytes de red propios | bytes | N/A | `0` (invariante) | `0` (invariante) | `0` (invariante) | `0` | `0` | **Exactamente `0`** | **`0` bytes** | Comparación con/sin observador |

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
