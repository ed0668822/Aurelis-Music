# Neural Core V3: piloto Kaggle

La validación CPU se inicia desde Kaggle CPU preflight en GitHub Actions. Guardar KAGGLE_API_TOKEN como secreto de Actions. Cada notebook es privado. La integración usa el cliente oficial fijado a una revisión. Un token válido debe permitir identificar su propietario y crear versiones privadas.



metrics.json registra las GPU visibles, PyTorch, CUDA, VRAM, almacenamiento, pérdida, velocidad, calidad y la comparación con el coseno de CED. Solo la primera GPU se usa en el piloto. La proyección y la cabeza tienen menos parámetros que la arquitectura objetivo: esta fase mide la utilidad de las etiquetas y el coste real. El ONNX piloto es experimental y requiere verificación ARM64 antes de integrarlo. Las transiciones, preferencias personales y secuencias reales requieren supervisión independiente. No se importan datos personales.


## Campaña autónoma de Aurelis Intelligence Beta

Consultar [estado de campaña](STATUS.md). El gestor de Kaggle reconcilia una operación por ejecución y persiste el estado en main. La acción pause conserva reservas y permite verificar la ejecución ya enviada. Arm valida autenticación y cuota antes de habilitar envíos. Reintentar un envío ambiguo requiere reconciliar el ID existente. Los checkpoints permanecen en versiones privadas de Kaggle. Las horas imputadas representan límites conservadores por sesión, mientras que la cuota disponible se consulta a Kaggle. El gestor nunca solicita TPU ni recursos de pago.

La campaña cubre recuperación, preparación FMA y experimentos de ranking acústico. Los módulos de AutoMix, secuencias reales, personalización y contexto ampliado requieren sus fuentes y pruebas específicas. La integración y activación Android se revisan por separado.
