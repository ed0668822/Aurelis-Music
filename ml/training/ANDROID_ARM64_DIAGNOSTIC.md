# Diagnóstico y Certificación de Aurelis Intelligence en ARM64

La prueba usa el APK Dev Debug ARM64, su APK de instrumentación y una copia privada del ONNX FP32 aprobado (más, opcionalmente, el bundle destilado `aurelis-unified/`). El SHA‑256 se comprueba tanto en el ordenador como en el dispositivo. Para preparar `fixture.json` de referencia en CPU, usa Python 3.11+, NumPy 1.26.4 y ONNX Runtime 1.20.1.

```bash
export RUNNER_TEMP="$(mktemp -d)"
mkdir -p "$RUNNER_TEMP/approved-ranking"
cp /ruta/privada/candidate.onnx "$RUNNER_TEMP/approved-ranking/"
python3 ml/training/android/ranking_fixture.py "$RUNNER_TEMP/approved-ranking/candidate.onnx" \
  5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7 \
  "$RUNNER_TEMP/approved-ranking/fixture.json"
./gradlew :app:assembleDevDebug :app:assembleDevDebugAndroidTest -Paurelis.abis=arm64-v8a
```

### Certificación en teléfono físico ARM64 (Fase 5 y Fase 6)

Conecta el teléfono físico por USB con `adb`, desactiva Wi‑Fi y datos móviles y usa la variante `devDebug`. El script verifica `ro.product.cpu.abi=arm64-v8a` y `ro.kernel.qemu!=1`, ejecuta paridad numérica, concurrencia con decodificación de audio y genera `$RUNNER_TEMP/arm64-certification.json`:

```bash
# Solo modelo aprobado actual:
AURELIS_PHYSICAL=true bash tools/test-approved-ranking-android.sh

# Incluyendo el estudiante destilado multi-semilla (Fase 6):
python3 ml/unified-intelligence/campaign_multiseed.py \
  --aip-path app/build/generated/aurelisIntelligence/assets/aurelis_models/AurelisIntelligence.aip \
  --out-dir "$RUNNER_TEMP/unified-campaign"
AURELIS_PHYSICAL=true \
AURELIS_UNIFIED_BUNDLE_DIR="$RUNNER_TEMP/unified-campaign/bundle/aurelis-unified" \
bash tools/test-approved-ranking-android.sh
```

### Expansión de corpus `FMA Large` + Evaluación sellada `MTG-Jamendo`

```bash
# 1. Validación acústica por streaming Range + particiones disjuntas por artista:
python3 ml/training/datasets/future_fma_capacity.py /ruta/frozen --validate-audio --audio-out data

# 2. Extracción CED-Mini + 7 bandas espectrales reales (16 kHz):
python3 ml/training/preprocessing/features.py

# 3. Evaluación externa sellada (128 artistas independientes de MTG-Jamendo):
python3 ml/training/datasets/jamendo_evaluate.py /ruta/jamendo \
  --unified-student "$RUNNER_TEMP/unified-campaign/bundle/aurelis-unified/unified_student_int8.onnx"
```

El informe `$RUNNER_TEMP/ranking-benchmark.txt` contiene `p50`, `p95` y `p99` de la cabeza a 1, 2 y 4 hilos, delta PSS y `0 underruns` durante reproducción concurrente. La calibración de producción se ejecuta con el reproductor inactivo y el dispositivo cargando, descartando la primera iteración y seleccionando el menor número de hilos dentro del 10 % de la mediana más rápida.
