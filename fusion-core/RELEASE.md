# Aurelis Fusion Core 2.0 · candidato experimental

Coordinador independiente con sesiones ONNX FP32 y pesos preentrenados congelados. Los paquetes de modelos incluyen las licencias, el manifiesto de procedencia y tensores de referencia de CI. `fusion-manifest.json` indica los parámetros por componente y `SHA256SUMS` verifica los archivos de esta publicación.

El ecualizador usa DSP provisional. Whisper Tiny es experimental. El ranker FP32 aprobado se verifica como componente auxiliar privado y se conserva en su fuente existente.

Los informes incluyen paridad numérica y pruebas con audio sintético en Linux ARM64. La ejecución en un Android físico y la calidad en un corpus independiente siguen pendientes. El ejecutable de prueba para Android se entrega por separado.

Este candidato se ejecuta localmente desde la CLI con WAV PCM16. Su código está en la etiqueta de esta publicación. [Licencia del proyecto](https://github.com/ed0668822/Aurelis-Music/blob/fusion-core/candidate/LICENSE)
