# Aurelis Intelligence Beta · preparación de módulos especializados

Los pesos aprobados de ranking acústico quedan como referencia. Los siguientes módulos requieren datos y evaluaciones específicos. Los checkpoints y diagnósticos de entrenamiento permanecen en Kaggle privado.

| Función | Entrada y propuesta | Datos y validación antes de integrar |
| --- | --- | --- |
| AutoMix | Compases, voces, energía y planes generados por el motor actual. Ordenar únicamente transiciones ya validadas por el motor. | Transiciones reales con derechos sobre audio y anotaciones. Medir alineación y solapamiento vocal frente al planificador actual. |
| AutoPlay y recomendaciones | Embeddings, contexto de reproducción, cola y diversidad. Proponer pistas elegibles. | Separar afinidad acústica de la predicción de siguiente pista. Para esta última usar sesiones públicas autorizadas y separación temporal. Medir nDCG, Recall y repetición. |
| Búsqueda | Ranking por audio CED y búsqueda por metadatos. | Medir recuperación por audio y por texto en conjuntos distintos. Validar con consultas y relevancia autorizadas antes de añadir un modelo de texto. |
| Letras | Consultas y marcas de tiempo mediante las fuentes ya autorizadas. | Mantener las fuentes actuales. Para entrenar alineación hacen falta audio y transcripciones sincronizadas con derechos compatibles. |
| Contexto musical | Rasgos acústicos, género y posibles etiquetas de instrumentos. | FMA permite preparar la tarea de género. Medir macro-F1 y mAP por etiqueta y fuente. Ritmo, BPM, instrumento y voz necesitan supervisión propia. |
| Proveedores | Filtrar por permisos, disponibilidad y decisión del usuario. | Mantener las decisiones de autorización deterministas. Medir cobertura y errores con los proveedores ya habilitados. |

Separar por grabación y artista, usar únicamente ejemplos licenciados y fijar la evaluación antes de abrir los datos reservados. Las preferencias individuales y los pesos adaptables se quedan en Android. La instrumentación de paridad ARM64 se describe en [la guía del dispositivo](intelligence-ranking-android.md).
