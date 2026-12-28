# P0 · Automatización reproducible de mediciones (dispositivos físicos y emuladores)

Herramienta local sin dependencias externas, **sin telemetría** y sin envíos remotos: `p0_measure.py`.

## Qué puede medirse en cada entorno

| Métrica | Teléfono físico (ADB) | Emulador Android (`ro.kernel.qemu=1`) | Sin dispositivo / CI |
| --- | --- | --- | --- |
| Tamaño APK (`arm64-v8a` / `armeabi-v7a`) | Sí (archivo local) | Sí (archivo local) | Sí (artefactos Release de GitHub Actions) |
| Latencia primer audio p50/p95 (frío y caliente) | Sí | Sí (solo orientativo, varía por host) | **PENDIENTE** |
| CPU (`ms/min`) | Sí (`/proc/<pid>/stat`) | Sí (solo comparativo relativo) | **PENDIENTE** |
| RAM (`TOTAL PSS max` MiB) | Sí (`dumpsys meminfo`) | Sí | **PENDIENTE** |
| Energía (`mWh / 30 min`) | Sí (`batterystats` + `voltage`) | **No soportado (`emulator_unsupported`)** | **PENDIENTE** |
| Tráfico de red por pista (`bytes/pista`) | Sí (`dumpsys netstats detail`) | Solo Wi-Fi / virtual (no datos móviles reales) | **PENDIENTE** |

## Comandos reproducibles

### 1. Verificar entorno disponible
```bash
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py device --check-only \
  --output docs/stream-intelligence/v2.1/p0-environment-check.json
```

### 2. Medir tamaño real de APK (local o artefactos Release de GitHub Actions)
```bash
# Desde archivos APK locales firmados:
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py apk \
  --arm64-apk "Aurelis Music V2.2_arm64-v8a.apk" \
  --arm32-apk "Aurelis Music V2.2_armeabi-v7a.apk" \
  --output docs/stream-intelligence/v2.1/p0-measured-apk-baseline.json

# Desde una ejecución oficial de Android CI:
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py apk \
  --gh-run-id 52250214609 --repo ed0668822/Aurelis-Music \
  --output docs/stream-intelligence/v2.1/p0-measured-apk-baseline.json
```

### 3. Medir 3 rondas en teléfono físico o emulador conectado por ADB
> No desinstales la app, no borres datos ni registres cookies/URLs temporales.

```bash
# Arranque en frío (Wi-Fi o móvil):
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py device \
  --mode cold --network-type mobile --rounds 3 --tracks 30 --duration-sec 1800 \
  --output p0-device-cold-mobile.json

# Arranque en caliente:
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py device \
  --mode warm --network-type wifi --rounds 3 --tracks 30 --duration-sec 1800 \
  --output p0-device-warm-wifi.json
```

En emulador Android (sin batería física real), el script etiqueta automáticamente energía como `emulator_unsupported` en vez de inventar un número.

### 4. Calcular presupuestos estrictamente con datos reales
```bash
python3 tools/stream-intelligence/p0-benchmarks/p0_measure.py budgets \
  --apk docs/stream-intelligence/v2.1/p0-measured-apk-baseline.json \
  --device p0-device-cold-mobile.json \
  --output docs/stream-intelligence/v2.1/p0-budgets-computed.json
```

Cualquier métrica sin ≥ 3 rondas reales (o sin medición APK) queda en `status: "PENDING"` con `baseline_B: null` y `frozen_limit: null`.

### 5. Ejecutar pruebas unitarias del medidor
```bash
python3 -m unittest discover -s tools/stream-intelligence/p0-benchmarks -v
```
