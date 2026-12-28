# P0 · Runbook de reproducción de la pérdida de voz (V2.1)

Estado: **Observación registrada (sin síntoma tras retirar JioSaavn) · validación experimental pendiente en teléfono del propietario · 0/20 intentos realizados**.  
Rama: `feat/si-v21-p0-voice-loss-baseline` · Base `main`: `acc5921cf4b8259b8d75a31a51d1675da3cd8f8e` (contiene `ac17de8b86757ac77619b07cddbe7bed313dd921`).

> [!IMPORTANT]
> **Observación del propietario (28 dic 2026):** la pérdida de voz dejó de ocurrir después de retirar JioSaavn (`ac17de8`). JioSaavn permanece retirado (D22). **La ausencia del síntoma no demuestra causalidad por sí sola**; la validación experimental controlada (`0/20` intentos) se conserva como **pendiente**. Este documento NO inventa mediciones ni marca pruebas de teléfono como realizadas. No desinstalar, borrar datos ni forzar un downgrade de la aplicación oficial.

## 1. Auditoría verificada del retiro de JioSaavn (`ac17de8`)

- Commit auditado: [`ac17de8b86757ac77619b07cddbe7bed313dd921`](https://github.com/ed0668822/Aurelis-Music/commit/ac17de8b86757ac77619b07cddbe7bed313dd921) (ancestro confirmado de `main`).
- En `app/src/main/java/com/music/aurelis/data/sources/SourceRegistry.kt`:
  - `sourcesForInit(...)` (línea 135) ejecuta `.filterNot { it.kind == SourceKind.MODULE || it.kind == SourceKind.JIOSAAVN }`, excluyendo configuraciones guardadas previas de JioSaavn al inicializar.
  - `BUILT_IN_KINDS` (líneas 441–450) contiene `AUDIUS`, `SOUNDCLOUD`, `BANDCAMP`, `INTERNET_ARCHIVE`, `OPENSUBSONIC`, `JELLYFIN`, `YOUTUBE`, `RADIO_BROWSER`. **Excluye `SourceKind.JIOSAAVN`.**
  - `OPT_IN_BUILT_IN_KINDS` (líneas 433–439) contiene `AUDIUS`, `SOUNDCLOUD`, `BANDCAMP`, `INTERNET_ARCHIVE`, `RADIO_BROWSER`. **Excluye `SourceKind.JIOSAAVN`.**
- Clases residuales en el árbol (no reactivadas ni eliminadas en P0): `app/src/main/java/com/music/aurelis/data/sources/JioSaavnSource.kt` y el brazo `SourceKind.JIOSAAVN` en `SourceRegistry.build(...)` (línea 400).
- Prueba unitaria automatizada en este PR: `P0VoiceLossAuditTest` confirma que tanto `BUILT_IN_KINDS`, `OPT_IN_BUILT_IN_KINDS` como `sourcesForInit(...)` excluyen `SourceKind.JIOSAAVN`.

## 2. Compilación de referencia y procedimiento ADB no destructivo

- Ejecuciones verificadas:
  - [Android 52235942859](https://github.com/ed0668822/Aurelis-Music/actions/runs/52235942859) (`main` · `ac17de8b86757ac77619b07cddbe7bed313dd921`) — **5/5 trabajos satisfactorios**.
  - [Android 52250214609](https://github.com/ed0668822/Aurelis-Music/actions/runs/52250214609) (`main` · `acc5921cf4b8259b8d75a31a51d1675da3cd8f8e`) — **5/5 trabajos satisfactorios**, APK firmadas reales medidas (`versionName=2.2`, `versionCode=1318`, `archive: false`, esquema v2 verificado) en [`p0-measured-apk-baseline.json`](p0-measured-apk-baseline.json).
- Procedimiento ADB reproducible y no destructivo (sin `logcat -c`, sin `dumpsys batterystats --reset`, sin `pm clear`, frío y caliente estrictamente separados y 30 reproducciones reales verificadas por ronda): ver [`tools/stream-intelligence/p0-benchmarks/README.md`](../../../tools/stream-intelligence/p0-benchmarks/README.md).
- Antes de ensayar en el teléfono: comprobar la versión instalada, la compatibilidad de actualización y que la lista efectiva de fuentes excluye JioSaavn. **No desinstalar, no borrar datos y no forzar una versión anterior.**

## 3. Protocolo exacto de ensayo en el teléfono del propietario

1. Fijar y anotar en `P0-voice-loss-matrix-template.md`:
   - Modelo de teléfono, versión de Android y versión/compilación instalada de Aurelis Music.
   - Salida original exacta (si es Bluetooth: modelo y códec negociado).
   - Salida de control: altavoz integrado o, si este fue la salida original, auriculares estéreo identificados.
   - Única pista afectada con ID autorizado, edición y segundo exacto del pasaje de **30 s** con voz confirmada.
   - Red y volumen constantes durante toda la matriz.
   - **Prohibido registrar cookies, tokens, cabeceras de autorización ni URLs temporales de streaming.**
2. Ejecutar **20 inicios independientes de reproducción**:
   - **10 intentos en la salida original:** 5 con ajustes/efectos habituales y 5 con todos los efectos desactivados (alternar condiciones).
   - **10 intentos en la salida de control:** 5 con ajustes/efectos habituales y 5 con todos los efectos desactivados (alternar condiciones).
   - Escuchar siempre el mismo pasaje de 30 s con voz confirmada.
   - Los intentos que no alcancen el pasaje se contabilizan **por separado** como incidencias previas y se repiten hasta completar 20 intentos válidos. **No contar repeticiones como canciones distintas.**
3. Si en cualquier intento se pierde la voz:
   - **Antes de revertir**, anotar segundo exacto, fuente efectiva, ID servido, formato, estado de efectos y salida.
   - Repetir el mismo pasaje con el **original forzado** y efectos desactivados.
   - Reintroducir **karaoke**, **espacialización** y **ecualización** uno a uno, manteniendo la salida constante.
   - Si el defecto sigue a una fuente → revisar edición e ID servido.
   - Si el defecto sigue a un efecto → aislar su estado y los cambios de pista.
   - **No reactivar JioSaavn bajo ninguna circunstancia.**

## 4. Criterios de cierre del incidente P0

| Resultado | Condición exacta | Acción siguiente |
| --- | --- | --- |
| `reproducido` | ≥ 1 episodio confirmado en el pasaje de 30 s | Abrir diagnóstico de causa raíz (fuente/edición vs efecto/estado) antes de atribuir causalidad |
| `no reproducido en estas condiciones` | 0 episodios en 20 intentos válidos completos | Registrar intento y condiciones; no declarar causalidad demostrada |
| `pendiente` | Pista afectada sin identificar o matriz < 20 intentos válidos | Mantener incidente abierto y separado del trabajo técnico de P1 |

## 5. Código de soporte añadido (apagado por defecto y reversible)

- `V21FeatureFlags.kt`: flags internos V2.1 centralizados en el namespace separado `asi_operational_v1`, **todos en `false` por defecto**, sin flag de telemetría.
- `P0VoiceLossDiagnosticRecord.kt`: registro local en memoria con sanitización explícita que elimina URLs temporales, query strings, cookies, tokens y cabeceras sensibles.
- Reversión: desactivar flags (`false` por defecto) y/o revertir el PR. Ningún comportamiento en producción cambia.
