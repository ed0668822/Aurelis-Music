# Aurelis Intelligence

- Preservar el reproductor, las decisiones deterministas y los proveedores autorizados. Ejecutar inferencia y entrenamiento fuera del hilo de audio. Compartir un presupuesto máximo de cuatro hilos de IA, incluidos los del runtime.
- Reutilizar el almacén de memoria, el perfil, los rankers y AutoMix existentes. Las decisiones neuronales son propuestas verificables. Validar límites y confianza antes de aplicarlas.
- Entrenar externamente solo con fuentes públicas de licencia verificada. Mantener audio local, preferencias y pesos personales en el dispositivo. Solo el módulo adaptable puede cambiar pesos en Android.
- Registrar revisiones, SHA-256, particiones por grabación y artista, métricas, parámetros aprendidos y comparaciones con las bases. Separar resultados medidos de trabajo pendiente.
- Usar Kaggle privado y gratuito, sin credenciales en código o notebooks. Guardar checkpoints recuperables fuera de Git y verificar ONNX FP32 y ARM64 antes de integrar.
