# Aurelis Intelligence

- Preservar el reproductor, las decisiones deterministas y los proveedores autorizados. Ejecutar inferencia fuera del hilo de audio. Compartir un presupuesto máximo de cuatro hilos de IA, incluidos los del runtime.
- Reutilizar el almacén de memoria, el perfil, los rankers y AutoMix existentes. Las decisiones neuronales son propuestas verificables. Validar límites y confianza antes de aplicarlas.
- El entrenamiento externo está retirado. No añadir Kaggle, notebooks, datasets de entrenamiento, credenciales ni workflows de entrenamiento.
- Mantener audio local, preferencias y pesos personales en el dispositivo. Solo el módulo adaptable existente puede cambiar pesos localmente.
- Conservar los modelos aprobados sin sustituirlos. Verificar SHA-256, contrato ONNX y compatibilidad ARM64 antes de cualquier cambio de empaquetado. Separar resultados medidos de trabajo pendiente.
