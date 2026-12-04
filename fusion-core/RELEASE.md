# Aurelis Fusion Core 2.0 · candidato experimental

Coordinador independiente con sesiones ONNX FP32 y pesos preentrenados congelados. Los paquetes de modelos incluyen las licencias, el manifiesto de procedencia y tensores de referencia de CI. `fusion-manifest.json` indica los parámetros por componente y `SHA256SUMS` verifica los archivos de esta publicación.

El ecualizador usa DSP provisional. Whisper Tiny es experimental. El ranker FP32 aprobado se verifica como componente auxiliar privado y se conserva en su fuente existente.

Los informes incluyen paridad numérica y pruebas con audio sintético en Linux ARM64. La ejecución en un Android físico y la calidad en un corpus independiente siguen pendientes. El ejecutable de prueba para Android se entrega por separado.

Este candidato se ejecuta localmente desde la CLI con WAV PCM16. Su código está en la etiqueta de esta publicación. [Licencia del proyecto](https://github.com/ed0668822/Aurelis-Music/blob/fusion-core/candidate/LICENSE)

## Uso

Extrae cada archivo de modelo en una carpeta bajo `models/` con el identificador del manifiesto como nombre. Por ejemplo, Basic Pitch se coloca en `models/pitch/`. Extrae la CLI aparte. Requiere Java 21.

```sh
aurelis-fusion-core/bin/aurelis-fusion-core models balanced analyze audio.wav RHYTHM,ACOUSTIC,HARMONY,TAGS,EQ
aurelis-fusion-core/bin/aurelis-fusion-core models reduced analyze audio.wav TRANSCRIPTION es
aurelis-fusion-core/bin/aurelis-fusion-core models maximum compare a.wav b.wav
```

La CLI analiza hasta 30 segundos por solicitud. Los modos `reduced`, `balanced` y `maximum` admiten 2, 4 y 6 trabajadores respectivamente. Si faltan los pesos privados del ranker, la comparación usa la similitud coseno de CED‑Mini. Las recomendaciones de EQ son ganancias acotadas y no procesan la reproducción de Aurelis Music.

Los resultados de referencia de licencias y modelos provienen de fuentes oficiales. Las pruebas de cooperación usan tonos y pulsos reproducibles, con métricas de confianza provisionales. La paridad de los grafos y del ranker no estima la exactitud en grabaciones reales ni la calidad de la transcripción cantada.
