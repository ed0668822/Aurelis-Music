# P4 · Arnés de referencia externa con `yt-dlp` (fuera de la APK)

`yt-dlp` se utiliza **únicamente como referencia externa** de laboratorio (D01) y **nunca** se empaqueta en la APK.

- Sin DRM, sin elusión de pagos y sin credenciales/cookies ajenas.
- Separa catálogo ausente de fallo técnico y registra el resultado por extractor antes del respaldo.
- No inventa mediciones cuando no se ejecuta en modo real.

## Verificación de sintaxis

```bash
python3 -m py_compile reference_runner.py
```

## Uso (modo plantilla por defecto, sin red)

```bash
python3 reference_runner.py --manifest /ruta/a/muestra-30-pistas.json --output /ruta/a/ref-ytdlp.json
```
