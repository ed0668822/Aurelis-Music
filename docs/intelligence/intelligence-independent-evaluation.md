# Aurelis Intelligence Beta · evaluación independiente

## Qué limitó la ampliación de FMA

La campaña terminó porque agotó el conjunto elegible del archivo, con 3.174 de las 5.000 grabaciones previstas. Conservó 1.000 grabaciones existentes y añadió 2.174. Las 2.656 candidatas elegibles tenían entrada en el ZIP. Se decodificaron 2.181, hubo 342 audios cortos o inválidos, 18 fallos de decodificación y 7 duplicados o grabaciones ya presentes. El lector ZIP estándar tardó 1.109,5 segundos. El tiempo límite no se agotó. El conjunto conserva 304 ejemplos archivados y separa 2.768 de entrenamiento, 51 de validación y 51 de prueba. Los filtros se aplican antes y después de decodificar. Los contadores anteriores no desglosan todos los descartes previos a la cola.

- Los filtros anteriores a la cola comprueban los permisos de cada pista, etiquetas, artistas reservados, identificadores y títulos normalizados.
- La preparación futura registra por separado el catálogo tras aplicar licencias y exclusiones históricas, los candidatos presentes, sus artistas y las pistas puestas en cola.
- Los intervalos de diferencia frente a cada referencia se calculan con remuestreo pareado de artistas. Los informes futuros muestran ambos extremos, pistas en cada conjunto, número de consultas recuperables y soporte mínimo por etiqueta donde corresponda. Los cortes de aprobación se conservan.

La campaña de ranking de 489.459 parámetros completó tres semillas. Los límites inferiores del intervalo frente al padre fueron −0,0179, −0,0165 y −0,0149. Se conservó el balanceado de 156.770 parámetros. El intervalo también impidió aprobar el clasificador de contexto ampliado. Sus 51 grabaciones de validación permitieron evaluar ocho etiquetas. Consultar [el estado y los hashes](../training/STATUS.md).

## Fuentes de evaluación y supervisión

[Song Describer 1.0.0](https://zenodo.org/records/10072001) ofrece un corpus de evaluación externo de MTG-Jamendo, con licencias por grabación y metadatos de género, instrumento y ambiente. Usar solo las grabaciones admitidas por la política de licencias. Comprobar audios y cruces de artistas y grabaciones antes de declarar independencia frente a FMA. Los objetivos acústicos de clasificación se pueden medir con estas etiquetas. La validación de AutoPlay necesita secuencias reales autorizadas y la de AutoMix transiciones y anotaciones compatibles. Las etiquetas de género e instrumento no aportan esa supervisión.
