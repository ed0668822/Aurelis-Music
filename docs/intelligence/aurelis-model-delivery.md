# Aurelis Intelligence — entrega de modelos

## Modelo de audio integrado

El APK de Android obtiene el paquete de modelos aprobado desde el GitHub Release fijado en `app/build.gradle.kts`. Gradle comprueba el tamaño y SHA-256 del paquete y copia los assets verificados al directorio generado. La aplicación no descarga modelos durante la reproducción.

El modelo existente y su contrato permanecen congelados. No hay flujo de entrenamiento ni actualización automática de pesos. No introducir credenciales de Kaggle ni descargas de notebooks en las tareas Gradle.

## Ranking acústico aprobado — referencia histórica

- Parámetros registrados: 156.770.
- SHA-256 registrado: `5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7`.
- Este hash identifica el candidato histórico validado; no autoriza a descargarlo desde Kaggle ni a reemplazar el paquete actualmente fijado.
- El antiguo mecanismo de staging desde Kaggle y sus workflows se retiraron. No reintroducirlos en CI.

La inferencia disponible en Android debe seguir siendo local y conservar el respaldo determinista. Cualquier modificación futura del paquete requiere comprobar primero su contenido real, la integridad, el contrato ONNX y las pruebas ARM64. No afirmar que un modelo está incluido o activo sin evidencia de compilación y ejecución.
