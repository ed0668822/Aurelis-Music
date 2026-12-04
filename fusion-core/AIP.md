# Aurelis Intelligence · candidato independiente

Aurelis Fusion Core 2.0 coordina expertos ONNX FP32 congelados. El AIP contiene los expertos licenciados, el ranker FP32 autorizado para redistribución en este paquete y los dos componentes propios entrenados. El manifiesto y los informes de esta prerelease registran el recuento, la compresión y los resultados. El ranker aprobado conserva la decisión de similitud mientras falte una validación integral. La ecualización conserva el respaldo DSP y activa las ganancias neuronales únicamente si la prueba de correcciones controladas alcanza su umbral.

## Instalación y futura integración

Verifica los archivos con `sha256sum --check SHA256SUMS`. Para la CLI independiente, extrae `aurelis-fusion-core.tar.gz` y ejecuta con Java 21:

```sh
aurelis-fusion-core/bin/aurelis-fusion-core install AurelisIntelligence.aip manifest.json ./private-models
```

Pasa el directorio devuelto a la CLI como primer argumento. Los modos admitidos son `reduced`, `balanced`, `maximum` y `automatic`.

En la futura integración, comprueba el hash de confianza del AIP incluido en los recursos del APK y usa `AipInstaller.installAsync` con un ejecutor de E/S y una ruta privada. Conserva la generación anterior hasta verificar la nueva. Para Android, usa el runtime y las dependencias de compresión de la ABI objetivo. Elige la entrada `AssetManager.open` y expón disponibilidad desde segundo plano. `FusionCore.setPlaybackActive` suspende la admisión y cancela trabajo de IA para ceder recursos al reproductor. El perfil usa un archivo privado con revisión, checksum y respaldo. Su eliminación requiere confirmación. Los contratos `MusicFeature` preparan las solicitudes de la aplicación y las decisiones siguen siendo propuestas.

El ejecutable Android ARM64 se reutilizó de la validación técnica de la prerelease anterior. Para probar los ONNX en el teléfono, copia el directorio instalado a un directorio temporal, extrae `android-probe-fixtures.tar.gz` encima y pasa ese directorio a `bash run-probe.sh` desde el archivo de la sonda. Los tensores de referencia quedan fuera del AIP. Las pruebas físicas, la calidad de transcripción cantada, la evaluación por tarea con referencias comparables y la validación con reproducción activa siguen pendientes. Consulta `training-and-evaluation.json` para la evaluación independiente de ranking y `compression.json` para la comparación de formatos. Esta prerelease es experimental.
