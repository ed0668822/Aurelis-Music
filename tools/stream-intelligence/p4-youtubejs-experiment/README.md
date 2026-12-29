# P4 · Experimento aislado YouTube.js (fuera de la APK)

Este entorno es **exclusivamente experimental** y permanece **fuera de la APK** y de Gradle (D29, D30, D31).

- No añade bytes a `arm64-v8a` ni `armeabi-v7a`.
- No elude DRM, pagos ni restricciones de acceso.
- No usa credenciales ni cookies ajenas.
- No realiza descargas masivas ni telemetría.

## Uso (cuando el propietario disponga de un manifiesto de pistas de referencia)

```bash
node --check probe-template.mjs
node probe-template.mjs --manifest /ruta/a/muestra-30-pistas.json --output /ruta/a/resultado-youtubejs.json
```

La plantilla lee un manifiesto JSON con pistas autorizadas (`[{ "id": "...", "title": "...", "artist": "...", "durationSec": 200 }]`) y emite un informe JSON homogéneo con `status: "NOT_EXECUTED_TEMPLATE"` hasta que el propietario decida instalar y probar `youtubei.js` localmente en un directorio temporal aislado.
