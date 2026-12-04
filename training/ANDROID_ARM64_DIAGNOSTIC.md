# Diagnóstico de Aurelis Intelligence en ARM64

La prueba usa el APK Dev Debug ARM64, su APK de instrumentación y una copia privada del ONNX FP32 aprobado. El SHA‑256 se comprueba en el ordenador y en el dispositivo. Para preparar `fixture.json` de referencia en CPU, usa Python 3.12, NumPy 1.26.4 y ONNX Runtime 1.20.1.

```bash
export RUNNER_TEMP="$(mktemp -d)"
mkdir -p "$RUNNER_TEMP/approved-ranking"
cp /ruta/privada/candidate.onnx "$RUNNER_TEMP/approved-ranking/"
python training/android/ranking_fixture.py "$RUNNER_TEMP/approved-ranking/candidate.onnx" \
  5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7 \
  "$RUNNER_TEMP/approved-ranking/fixture.json"
./gradlew :app:assembleDevDebug :app:assembleDevDebugAndroidTest -Paurelis.abis=arm64-v8a
```

Para medir un teléfono físico, conecta ADB por USB, desactiva Wi-Fi y datos móviles y usa la variante Dev en un dispositivo de prueba. La prueba comprueba que Android no tenga una red activa antes y después del caso de audio.

```bash
AURELIS_PHYSICAL=true bash scripts/test-approved-ranking-android.sh
```

El informe `$RUNNER_TEMP/ranking-benchmark.txt` contiene p50, p95 y p99 de la cabeza a 1, 2 y 4 hilos. La referencia de dos hilos con arena activa corre en un proceso independiente. Las muestras de memoria incluyen carga de la referencia, carga de ONNX, ejecución y liberación. PSS corresponde al proceso entero y el tamaño del heap nativo se registra aparte.

La segunda prueba decodifica un WAV local y ejecuta CED‑Mini más la cabeza aprobada. Mientras se reproduce verifica avance del reloj, errores, rebuffering y underruns del sink. Los tiempos por configuración de la cadena completa se miden con el reproductor detenido. Los resultados de Actions corresponden al emulador x86_64 con APK ARM64. La ejecución USB en ARM64 físico es el requisito de aceptación del dispositivo.

La calibración de producción se ejecuta con el reproductor inactivo y el dispositivo cargando. Usa una forma de onda fija, descarta la primera ejecución y escoge el menor número de hilos dentro del 10 % de la mediana más rápida. Durante la reproducción se evalúan solo las configuraciones medidas de hasta dos hilos.
