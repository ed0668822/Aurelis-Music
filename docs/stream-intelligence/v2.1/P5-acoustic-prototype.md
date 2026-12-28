# P5 · Prototipo acústico aislado (D13 y D17)

Rama: `feat/si-v21-p5-acoustic-prototype` (apilada sobre `feat/si-v21-p4-providers-compatibility`).  
Estado: **Prototipo aislado apagado por defecto (`p5AcousticPrototype = false`) · cero cambios nuevos de plataforma en reproducción**.

## 1. Arquitectura en 4 pasos separados

`IsolatedAcousticPrototype` (Kotlin/JVM puro, sin dependencias nativas nuevas, compatible ARM64/ARM32):
1. **Alineación temporal (`AlignmentResult`):** estima `lagMs` y `alignmentConfidence` por correlación normalizada de envolventes de energía. **Separada de la identidad acústica.**
2. **Selección progresiva de fragmentos y omisión de silencios (D17):** recorre ventanas estratégicas repartidas por la pista (inicio, tramos medios y final para capturar voz tardía) omitiendo segmentos por debajo del umbral RMS de silencio.
3. **Identidad acústica (`AcousticIdentityResult`):** firma espectral multi-banda (FFT con ventana Hann sobre 14 bandas logarítmicas de 60 Hz a 6 kHz) tras alinear temporalmente.
4. **Correspondencia vocal (`VocalCorrespondenceResult`, D13):** evalúa la razón de energía en banda vocal (300 Hz–3,4 kHz):
   - Veta candidatos instrumentales/karaoke cuando el original tiene voz confirmada.
   - Preserva instrumentales legítimas cuando **ambos** carecen de voz y coinciden acústicamente y en metadatos.
   - Detecta voz tardía al usar el pico vocal entre las ventanas estratégicas no silenciosas.

Solo emite `VerifiedEquivalenceEntry` (con `sourceEditionId`, `candidateEditionId`, `verifierVersion`, veredicto y caducidad) si pasan metadatos + alineación + identidad + vocal.

## 2. Privacidad y aislamiento

- **0 bytes de audio persistidos** (`audioBytesPersisted == 0L`).
- **0 huellas transmitidas** (`fingerprintsTransmitted == 0L`).
- `V21AcousticPrototypeGate.isLiveCrossPlatformSwitchAllowed()` fijado en **`false`**.

## 3. Validación sintética y pendiente

- Pruebas unitarias en `IsolatedAcousticPrototypeTest` cubren: positivo vocal con desfase, voz tardía, silencios omitidos, instrumental legítima, karaoke/sin voz vetado, mezcla/grabación distinta vetada y métricas de `AcousticPrototypeBenchmarker` (FP/FN/latencia).
- **Pendiente:** evaluar frente a pares reales autorizados y etiquetados dentro de los presupuestos congelados de P0 antes de conectar el prototipo o habilitar cualquier cambio de plataforma. Si no supera P1 dentro de presupuestos, detener el prototipo.

## 4. Reversión

Mantener `p5AcousticPrototype = false` (por defecto) o revertir el PR.
