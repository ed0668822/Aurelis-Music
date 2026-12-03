# Piloto de Aurelis Intelligence Beta en Kaggle

Kaggle autenticó la cuenta `emmanuel503xd` y confirmó 30,00 horas gratuitas antes de la solicitud. La preparación CPU con FMA terminó después de corregir el entorno de Python 3.13. La sesión GPU completó tres épocas de entrenamiento FP32 sobre vectores de CED-Mini. [Registro de envío](https://github.com/ed0668822/Aurelis-Music/actions/runs/47009183008)

El notebook v1 observó dos Tesla T4 de 14,56 GiB cada una. El entrenamiento usó la primera. PyTorch 2.11.0+cu130, CUDA 13.0 y 19,50 GiB de almacenamiento libre. El pico de memoria asignada por PyTorch fue 19,45 MiB. El modelo piloto entrenó 105.525 parámetros. El corpus incluyó 127 grabaciones con 89 para entrenamiento, 20 para validación y 18 para prueba.

| Medida | Piloto | Coseno CED-Mini |
| --- | ---: | ---: |
| Mejor nDCG@10 en validación, 15 consultas | 0,4665 | 0,4916 |
| nDCG@10 en prueba, 14 consultas | 0,7446 | 0,7979 |
| Recall@10 en prueba, 14 consultas | 0,8000 | 0,8857 |

La pérdida de entrenamiento bajó de 0,8011 a 0,7836 y la de validación de 0,6842 a 0,6707. Los tramos cronometrados de las tres épocas sumaron 1,14 segundos. Esta medición con 89 grabaciones y tres lotes por época excluye la preparación, el arranque del notebook y la evaluación. La relevancia usa etiquetas de género entre artistas.

El piloto quedó por debajo del coseno de CED-Mini en validación y prueba. El umbral configurado dejó el candidato fuera de exportación. El entrenamiento principal y la integración Android siguen pendientes.

GitHub Actions descargó `checkpoint.pt` y `metrics.json` de la versión privada del notebook y calculó sus hashes. La recuperación del archivo quedó comprobada. Continuar desde él en otra sesión sigue pendiente de prueba.

- `checkpoint.pt` · `f228767574eb722ef17bb6371ac0ba8bcdfbd9b65f24a5f6cd3acc6914545cdc`
- `metrics.json` · `9c2fd063bce32cdc1386e813cefd82466cd2bcec03ffb2cd98b4db90e9754f82`

[Notebook privado y checkpoint](https://www.kaggle.com/code/emmanuel503xd/aurelis-v3-pilot-fa7c43d7cf69/output) · [Verificación de métricas y archivos](https://github.com/ed0668822/Aurelis-Music/actions/runs/47009854626)
