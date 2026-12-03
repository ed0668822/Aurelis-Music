# Aurelis Intelligence Beta · preparación de ranking en Android

El ranking candidato consume un tensor FP32 `ced_embedding` de forma `[1,256]`, la media de dos cortes CED-Mini de 10 s conforme al manifiesto del entrenamiento. Produce `tag_logits` y `vector`. El balanceado aprobado devuelve 98 logits de etiquetas y un vector de 256 dimensiones. `BalancedMusicRanker` comprueba el hash y las formas, y solicita un hilo del presupuesto compartido antes de cargar o consultar la sesión. El Android actual conserva su ruta determinista y los modelos auxiliares de AutoMix.

## Comprobación de integración

1. Obtener el artefacto aprobado en la evaluación reservada y verificar SHA-256, firmas, pesos internos FP32, opset y contrato de entradas y salidas. Usar el hash de CED-Mini ya fijado por Gradle y el mismo orden de normalización que el entrenamiento.
2. Comprobar en ARM64 la carga con los dos empaquetados del runtime. Usar vectores de referencia públicos y comparar con ONNX Runtime CPU con `atol=1e-4` y `rtol=1e-4`. Medir p50, p95 y el pico de memoria tras calentamiento.
3. Enlazar el ranking en el trabajador de descubrimiento tras validar el modelo. Alimentar Local Music, AutoPlay y recomendaciones desde la misma caché versionada. Cancelar consultas caducadas y comprobar fallback al faltar permiso de biblioteca, características, memoria o tiempo de cómputo.
4. Probar reproducción prolongada y concurrencia con AutoMix. Contabilizar los hilos internos de ONNX en el máximo global de cuatro. Ejecutar la validación en modo sin red antes de activar el candidato.

La cabeza de ranking y el núcleo completo son entregables distintos. El modelo de selección depende de los resultados auditados de tres semillas y de la prueba independiente.


## Prueba numérica en ARM64

La prueba instrumental `RankingOnnxArm64Test` ejercita el runtime de Android con el candidato balanceado aprobado y casos numéricos fijos. Las salidas de CPU se generan mediante `python training/android/ranking_fixture.py candidate.onnx SHA256 fixture.json` en un entorno con NumPy y ONNX Runtime. Las entradas de esta prueba validan el contrato del runtime.

Compilar e instalar la APK Dev Debug ARM64 y su APK de instrumentación. Copiar `candidate.onnx` y `fixture.json` a `files/ranking-verification/` usando `adb exec-in run-as com.dev.aurelis`. Ejecutar la clase con `adb shell am instrument -w -e class com.music.aurelis.intelligence.RankingOnnxArm64Test -e aurelisRankerSha256 SHA256 com.dev.aurelis.test/androidx.test.runner.AndroidJUnitRunner`. Repetir con cada empaquetado candidato del runtime. Los archivos temporales se mantienen fuera de Git.


```bash
adb shell run-as com.dev.aurelis mkdir -p files/ranking-verification
adb exec-in run-as com.dev.aurelis sh -c 'cat > files/ranking-verification/candidate.onnx' < candidate.onnx
adb exec-in run-as com.dev.aurelis sh -c 'cat > files/ranking-verification/fixture.json' < fixture.json
```

## Verificación automatizada del ONNX aprobado

El workflow `aurelis-approved-model-android.yml` recupera el ONNX privado por SHA-256, genera la referencia CPU e instala el APK Dev Debug con ABI ARM64 explícita. Ejecuta `verifiedCandidateMatchesReferenceInArm64Apk` con el artefacto real, compara valores y registra latencia y PSS del proceso. La imagen x86_64 con traducción ARM64 es una prueba de compatibilidad, no un benchmark nativo. `verifiedCandidateMatchesReferenceOnArm64` conserva la exigencia de dispositivo nativo. No se suben los pesos ni las referencias privadas como artefactos del repositorio público. Ningún resultado activa automáticamente el encoder o cambia el modelo aprobado.
