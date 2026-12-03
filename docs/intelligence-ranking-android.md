# Aurelis Intelligence Beta · preparación de ranking en Android

El ranking candidato consume un tensor FP32 `ced_embedding` de forma `[1,256]`, la media de dos cortes CED-Mini de 10 s conforme al manifiesto del entrenamiento. Produce `tag_logits` y `vector`. La dimensión de salida depende del método y deberá venir en el manifiesto del candidato aprobado. El Android actual conserva su ruta determinista y los modelos auxiliares de AutoMix.

## Comprobación de integración

1. Obtener el artefacto aprobado en la evaluación reservada y verificar SHA-256, firmas, pesos internos FP32, opset y contrato de entradas y salidas. Usar el hash de CED-Mini ya fijado por Gradle y el mismo orden de normalización que el entrenamiento.
2. Comprobar en ARM64 la carga con los dos empaquetados del runtime. Usar vectores de referencia públicos y comparar con ONNX Runtime CPU con `atol=1e-4` y `rtol=1e-4`. Medir p50, p95 y el pico de memoria tras calentamiento.
3. Enlazar el ranking en el trabajador de descubrimiento tras validar el modelo. Alimentar Local Music, AutoPlay y recomendaciones desde la misma caché versionada. Cancelar consultas caducadas y comprobar fallback al faltar permiso de biblioteca, características, memoria o tiempo de cómputo.
4. Probar reproducción prolongada y concurrencia con AutoMix. Contabilizar los hilos internos de ONNX en el máximo global de cuatro. Ejecutar la validación en modo sin red antes de activar el candidato.

La cabeza de ranking y el núcleo completo son entregables distintos. El modelo de selección depende de los resultados auditados de tres semillas y de la prueba independiente.
