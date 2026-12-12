# Auditoría de integración del piloto

Revisión examinada: d54ed5a7f4ccb50e94c467bb1d12f0a26e94bc3d, rama main. Esta auditoría de código identifica las interfaces existentes. Las mediciones Android y Kaggle requieren ejecución en su hardware.

| Área | Comportamiento observado | Punto de integración |
|---|---|---|
| Modelo empaquetado | Gradle verifica el SHA-256 de CED-Mini. BundledIntelligenceModel distingue presencia de disponibilidad del runtime. | Comprobar contrato [1,160000] → [1,256], operadores y paridad en ARM64 antes de activar decisiones. |
| Acústica | NeuralMusicEmbedding.from construye una representación de 12 componentes a partir de TrackAnalysis. | Conservarla para el fallback. Versionar aparte los vectores CED y la identidad del modelo por checksum. |
| Memoria y aprendizaje | IntelligenceMemory prepara el perfil y registra reproducción, saltos y enriquecimiento acústico. NeuralPreferenceModel.fit aprende de filas locales. AdaptiveTasteModel aporta otra señal. | La futura sección adaptable debe reutilizar la memoria y su revisión. El piloto externo utiliza etiquetas públicas de pistas. |
| AutoMix | CrossfadeController observa snapshot, ajustes y modo, llama a IntelligenceAutoMix.learn/renderEase y aplica easeFader a curvas ya construidas. | Evaluar candidatos antes de la transición. Mantener límites deterministas y continuidad si falta inferencia o baja la confianza. |
| Descubrimiento | Hay rankers específicos de feed, biblioteca, descubrimiento online y AutoPlay local, además de gestión de cola. | Comparar contra sus resultados y combinar señales respetando permisos, dislikes y cola manual. |
| Presupuesto | IntelligenceBudget regula candidatos y ejemplos por modo. REDUCED devuelve 0/0, BALANCED 240/48 y MAXIMUM 850/128. | El control de hilos de cómputo y sesiones ONNX necesitará medir el total del proceso. |
| Auxiliares | assets contiene beat_this_final0_q8.onnx y vocals_umxhq_int8.onnx. Gradle contempla el runtime completo 1.28.0 y un AAR reducido de AutoMix. | Comprobar los dos runtimes. Medir parámetros, latencia y pico RSS de cada auxiliar por separado. |

El objetivo sigue siendo aproximadamente 20 M de parámetros, incluidos 9.560.704 congelados de CED-Mini y aproximadamente 400.000 entrenables localmente. El piloto mide una proyección de 256 a 128 y una cabeza de etiquetas; no realiza entrenamiento en el teléfono. Los módulos de transición necesitan ejemplos reales con derechos y evaluación frente al planificador determinista. Las recomendaciones personalizadas requieren interacciones autorizadas. La afinidad de etiquetas entre pistas y la calidad de una transición son resultados diferentes.

El escalado de GPU se calculará tras una ejecución completada. Usar segundos de preparación, muestras por segundo, duración por época, tiempo de evaluación y persistencia efectiva de checkpoints. La cuota restante debe consultarse de nuevo antes de lanzar cada sesión. Registrar por separado tiempo de pared y número de GPU asignadas.
