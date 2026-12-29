# P0 · Automatización reproducible y no destructiva de mediciones (V2.1)

Herramienta local sin dependencias externas, **sin telemetría**, sin envíos remotos y **sin alterar registros ni estadísticas globales del teléfono**: [`p0_measure.py`](p0_measure.py).

## Garantías no destructivas (teléfono habitual del propietario)

- **Nunca** ejecuta `adb logcat -c` (el historial de logcat se lee con `adb logcat -d -v epoch` filtrado estrictamente por ventana temporal `start_epoch .. end_epoch + 1.0`).
- **Nunca** ejecuta `adb shell dumpsys batterystats --reset` (el consumo se calcula mediante diferencia `después - antes`, marcando `INVALID_CHARGING` si el teléfono estuvo conectado a carga).
- **Nunca** ejecuta `pm clear`, desinstalaciones ni borrado de la base de datos local, Replay o preferencias.
- `am force-stop com.music.aurelis` **solo** se ejecuta si pasas explícitamente `--allow-app-stop` y **únicamente** en rondas `cold` (nunca en `warm`).
- Ninguna ronda se contabiliza si no verifica **30 reproducciones reales** (y 30 pistas distintas cuando se usa manifiesto o IDs en logcat).
- Ningún presupuesto se congela (`budgets_frozen: false`, `frozen_limit: null`) mientras falten rondas válidas, energía física, datos móviles o APK desempaquetados reales de ambas ABI.

## Qué puede medirse en cada entorno

| Métrica | Teléfono físico (ADB) | Emulador Android (`ro.kernel.qemu=1`) | Sin dispositivo / CI |
| --- | --- | --- | --- |
| Tamaño real APK desempaquetado (`arm64-v8a` / `armeabi-v7a`) | Sí (archivo local `.apk` o `.zip`) | Sí (archivo local `.apk` o `.zip`) | Sí (descarga temporal y desempaquetado de artefactos Release de GitHub Actions) |
| Latencia primer audio p50/p95 (frío y caliente, separados) | Sí (≥ 3 rondas × 30 pistas) | Sí (solo orientativo) | **PENDIENTE** |
| CPU (`ms/min`) | Sí (`/proc/<pid>/stat`) | Sí (solo comparativo relativo) | **PENDIENTE** |
| RAM (`TOTAL PSS max` MiB) | Sí (`dumpsys meminfo`) | Sí | **PENDIENTE** |
| Energía (`mWh / 30 min`, sin cargador) | Sí (delta `batterystats` + `voltage`) | **No soportado (`EMULATOR_UNSUPPORTED`)** | **PENDIENTE** |
| Tráfico de red móvil por pista (`bytes/pista`) | Sí (delta `dumpsys netstats detail`) | No representativo de datos móviles | **PENDIENTE** |

## Procedimiento ADB paso a paso para completar las mediciones pendientes

### 1. Verificar entorno ADB y versión instalada
```bash
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py device --check-only \
  --git-sha acc5921cf4b8259b8d75a31a51d1675da3cd8f8e \
  --output docs/stream-intelligence/v2.1/p0-environment-check.json
```

Conectar el teléfono por USB o **ADB inalámbrico** (obligatorio para rondas de energía sin cable de carga) y confirmar que la versión instalada coincide con `versionName=2.2`, el `versionCode` y el `git_sha` medidos en `p0-measured-apk-baseline.json`, con **JioSaavn retirado** y todos los flags V2.1 apagados.

### 2. Preparar el manifiesto de 30 pistas autorizadas
Copiar [`sample-30-tracks-manifest.template.json`](sample-30-tracks-manifest.template.json) a un archivo local (fuera de git si contiene IDs privados), completar las 30 plazas autorizadas (5 internacionales, 5 latinas, 5 japonesas, 5 con instrumental, 4 ediciones alternativas, 3 colaboraciones y 3 fallos conocidos) y **no** dejar entradas `PENDING`.

### 3. Medir tamaño real de APK desempaquetado (no el contenedor ZIP)
```bash
# Desde archivos APK locales firmados (o ZIP que contengan un único .apk):
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py apk \
  --arm64-apk "Aurelis Music V2.2_arm64-v8a.apk" \
  --arm32-apk "Aurelis Music V2.2_armeabi-v7a.apk" \
  --output docs/stream-intelligence/v2.1/p0-measured-apk-baseline.json

# O descargando temporalmente desde una ejecución oficial de Android CI (se elimina al salir):
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py apk \
  --gh-run-id 52250214609 --repo ed0668822/Aurelis-Music \
  --output docs/stream-intelligence/v2.1/p0-measured-apk-baseline.json
```

### 4. Ejecutar 3 rondas comparables en frío y 3 en caliente por tipo de red
> Usa `--round-wait-mode manual` si prefieres reproducir manualmente las 30 pistas y pulsar Enter al concluir cada ronda, o `--round-wait-mode duration --duration-sec 1800` para captura continua.  
> Para medir energía (`mWh/30min`) desconecta el cargador y usa ADB inalámbrico; si se detecta carga, la ronda marca `INVALID_CHARGING`.

```bash
# Red móvil (3 rondas cold + 3 rondas warm estrictamente separadas):
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py device \
  --mode both --allow-app-stop --network-type mobile \
  --rounds 3 --tracks 30 --manifest /ruta/local/manifest-30.json \
  --round-wait-mode manual \
  --git-sha acc5921cf4b8259b8d75a31a51d1675da3cd8f8e \
  --output p0-device-mobile.json

# Red Wi-Fi (3 rondas cold + 3 rondas warm estrictamente separadas):
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py device \
  --mode both --allow-app-stop --network-type wifi \
  --rounds 3 --tracks 30 --manifest /ruta/local/manifest-30.json \
  --round-wait-mode manual \
  --git-sha acc5921cf4b8259b8d75a31a51d1675da3cd8f8e \
  --output p0-device-wifi.json
```

Si una ronda no alcanza 30 reproducciones verificadas (`INVALID_INCOMPLETE_PLAYBACKS`), no coincide con la red solicitada (`INVALID_NETWORK_MISMATCH`) o el proceso no estaba detenido en frío sin `--allow-app-stop` (`INVALID_APP_NOT_COLD`), **sus métricas quedan en `null` y no se agregan**.

### 5. Calcular presupuestos (sin congelar datos incompletos)
```bash
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py budgets \
  --apk docs/stream-intelligence/v2.1/p0-measured-apk-baseline.json \
  --device p0-device-mobile.json \
  --device p0-device-wifi.json \
  --output docs/stream-intelligence/v2.1/p0-budgets-computed.json
```

Solo se establece `budgets_frozen: true` y se rellenan valores `frozen_limit` cuando **todos** los presupuestos tienen ≥ 3 rondas válidas de 30 reproducciones en teléfono físico, ambas APK desempaquetadas reales están medidas y la procedencia (`git_sha`, `version_name`, `version_code`, `abi`) coincide sin discrepancias.

### 6. Ejecutar pruebas unitarias del medidor
```bash
python3 -B -m unittest discover -s tools/stream-intelligence/p0-benchmarks -v
```
