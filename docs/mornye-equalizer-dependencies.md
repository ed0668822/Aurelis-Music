# Aurelis Music — Mornye Equalizer Migration (`feat/mornye-equalizer-migration`)

## 1. Referencias verificadas (P0)

- **Repositorio destino:** `ed0668822/Aurelis-Music`
  - **Commit base en `main`:** `b6a5c187ad8295a1bf9f6549580d6d2340b70883` (`chore(skills): remove question limit from plan-war-room`, posterior a CI 5/5 en run `52672459051`).
  - **Licencia destino:** `GPL-3.0`.
- **Repositorio origen:** `mornyeapp/Mornye`
  - **Commit de referencia:** `9a11d2278df0c7ca1ff5416de430e663c31de650`.
  - **Licencia origen:** `LGPL-3.0` (`GNU Lesser General Public License v3.0`).
  - **Compatibilidad legal:** Compatible con `GPL-3.0` conforme a LGPL-3.0 §3. Todos los archivos adaptados conservan encabezados `SPDX-License-Identifier: LGPL-3.0-or-later` y atribución explícita a `mornyeapp/Mornye (commit 9a11d22)`.
- **Exclusión de red (restricción obligatoria):** El directorio remoto `AutoEq` de Mornye (`autoeq_directory.dart`) consulta GitHub vía HTTP. Se excluyó cualquier descarga remota para cumplir la política local-first / cero servidores adicionales; en su lugar se incluye importación y exportación 100 % offline de listas de filtros en texto plano formato Equalizer APO / AutoEq (`.txt`) y preajustes `.json`.

## 2. Mapa de archivos y dependencias

Rutas relativas a `app/src/main/java/com/music/aurelis/`:

| Archivo | Rol | Depende de | Usado por |
|---|---|---|---|
| `playback/equalizer/MornyeEqualizerModels.kt` | Modelos de dominio: filtros RBJ (`peak`, `lowshelf`, `highshelf`), 5/10/15/31 bandas ISO, preamp, compensación automática de ganancia (grilla 241 pts / 24 pts/oct), graves/agudos, balance, bypass A/B igualado en sonoridad, 10 preajustes integrados, clave de salida sin datos sensibles. | `playback/AudioRouting.kt` | `MornyeEqualizerDsp`, `MornyeEqualizerCodec`, `MornyeEqualizerStore`, `ui/equalizer/*`, `EqualizerScreen` |
| `playback/equalizer/MornyeEqualizerFilterText.kt` | Parser y formateador offline de listas Equalizer APO / AutoEq (`.txt`, máx. 64 KB, hasta 20 filtros). | `MornyeEqualizerModels` | `MornyeEqualizerStore` |
| `playback/equalizer/MornyeEqualizerCodec.kt` | Serialización JSON (`org.json`, sin reflexión/R8) para estado, perfiles por dispositivo, preajustes `.json` (`mornye-equalizer` v1) y migración idempotente/reversible desde preferencias legadas de Aurelis. | `MornyeEqualizerModels`, `shared/.../EqualizerCurve.kt` | `MornyeEqualizerStore` |
| `playback/equalizer/MornyeEqualizerStore.kt` | Fuente única reactiva (`StateFlow<MornyeEqualizerState>`) compartida por Ajustes, menú del reproductor, `PlaybackService`, `AudioPipelineDialog` y AUI 2.0. Persiste en el mismo `SharedPreferences` de `AppSettings`. | `MornyeEqualizerCodec`, `MornyeEqualizerFilterText`, `intelligence/unified/EqPresetId` | `AppSettings`, `PlaybackService`, `EqualizerScreen`, `SongActionsMenu`, `AudioPipelineDialog` |
| `playback/equalizer/MornyeEqualizerDsp.kt` | Motor DSP único en precisión `Double` sobre `AudioBlock` Float32: cascada RBJ Direct Form II Transposed, rampa lineal 5 ms, balance estéreo, compresor feed-forward vinculado y limitador de picos −0,5 dBFS (`0.9440609`, 60 ms). Bypass bit-exact sin tocar muestras cuando está apagado. | `MornyeEqualizerModels`, `playback/audio/AudioBlock` | `playback/EqualizerProcessor.kt` |
| `playback/EqualizerProcessor.kt` | Único procesador de ecualización en `DspChain` (delegando íntegramente a `MornyeEqualizerDsp`). | `MornyeEqualizerDsp`, `PcmBoundary` | `playback/audio/DspChain.kt`, `PlaybackService.kt` |
| `playback/audio/DspChain.kt` | Cadena canónica `Spatial -> Equalizer -> Transition -> Loudness`; evita doble limitación cuando el limitador de Mornye está activo. | `EqualizerProcessor` | `PrecisionAudioSink`, `PlaybackService` |
| `playback/PlaybackService.kt` | Observa `AudioOutputStatus.current` para cambio automático de perfil por dispositivo y publica `MornyeEqualizerStore.state.playing` a ambos decks (`A` y `B`). | `MornyeEqualizerStore`, `AudioOutputStatus`, `EqualizerProcessor` | Servicio de reproducción Media3 |
| `data/settings/AppSettings.kt` | Inicializa `MornyeEqualizerStore.init(prefs)` y sincroniza `equalizerEnabled` con AUI 2.0 / `Aui2ToolExecutor`. Conserva intactas las claves legadas `equalizer_*` en disco para reversión segura. | `MornyeEqualizerStore` | Toda la app |
| `ui/equalizer/MornyeEqualizerTheme.kt` | Paleta azul original de Mornye (`#0071E3` claro / `#0A84FF` oscuro, tarjetas agrupadas, verde en switches, rojo solo destructivo). | Compose Material3 | `EqualizerScreen` y componentes `ui/equalizer/*` |
| `ui/equalizer/MornyeEqualizerCurve.kt` | Gráfica Canvas logarítmica 20 Hz–20 kHz (±18 dB) con spline cúbico monótono Fritsch–Carlson (gráfico) y evaluación de 120 pasos (paramétrico). | `MornyeEqualizerModels`, `MornyeEqualizerTheme` | `EqualizerScreen` |
| `ui/equalizer/MornyeEqualizerControls.kt` | Controles Mornye: tarjetas agrupadas, `MornyeSegmentedControl`, `MornyeLevelSlider` (horizontal/vertical con arrastre independiente para scroll de 15/31 bandas), switches y filas. | `MornyeEqualizerTheme`, `ui/haptics` | `EqualizerScreen`, `MornyeEqualizerSheets` |
| `ui/equalizer/MornyeEqualizerSheets.kt` | Hojas modales y diálogos: selector/gestión de preajustes, guardar preajuste, editor paramétrico (tipo, frecuencia log, ganancia, Q log y entrada numérica exacta). | `MornyeEqualizerControls`, `MornyeEqualizerModels` | `EqualizerScreen` |
| `ui/screens/EqualizerScreen.kt` | Pantalla completa del ecualizador Mornye (única vista compartida por ambos accesos). | `MornyeEqualizerStore`, `AudioOutputStatus`, `BitPerfectOutput`, `ui/equalizer/*` | `MainActivity.kt` (`AppRoute.Equalizer`) |
| `ui/components/SongActionsMenu.kt` + `MainActivity.kt` | Acceso desde el menú de opciones del reproductor (`⋯`) sin añadir botones permanentes al reproductor. | `MornyeEqualizerStore`, `AppRoute.Equalizer` | Reproductor Now Playing |

## 3. Compatibilidad de rutas de salida y modos exclusivos (D03)

| Ruta / Modo | Comportamiento del ecualizador |
|---|---|
| Altavoz integrado | Activo en `PrecisionAudioSink -> DspChain`, perfil `speaker` o general. |
| Auriculares con cable | Activo, perfil independiente `wired:<nombre>` con selección automática. |
| Bluetooth (A2DP / LE Audio) | Activo, perfil independiente `bluetooth:<nombre>` (direcciones MAC filtradas por privacidad). |
| USB DAC (mezclador Android) | Activo, perfil independiente `usb:<nombre>`. |
| Bit-Perfect / Direct USB / Hi-Res exclusivo | `BitPerfectRoutingSink` omite completamente `PrecisionAudioSink` y `DspChain`. La pantalla muestra aviso informativo sin interrumpir reproducción ni alterar preferencias guardadas. |
| Bitstream sin decodificar (offload/passthrough) | `PrecisionAudioSink` opera en modo legacy (`dspAvailable = false`); el ecualizador se omite de forma segura. |

## 4. Límites protegidos intactos

- `applicationId`: `com.music.aurelis` (`com.dev.aurelis` en `dev`), nombre oficial `Aurelis Music`, firma, `MainActivity`, `versionCode`/`versionName` sin cambios.
- Base de datos musical local, `ListeningStats`, Replay, ranking global, Stream Intelligence, fondo del reproductor y barras Liquid Glass sin cambios.
- `shared/src/commonMain/kotlin/com/music/aurelis/playback/EqualizerCurve.kt` y `PeakLimiter.kt` conservados para compatibilidad total con `Aui2EqEngine` y el módulo `shared`.

## 5. Umbrales de rendimiento y pruebas pendientes en hardware físico

- **Umbral JVM verificado (`MornyeEqualizerTest`):** 60 s de audio estéreo a 48 kHz con 31 bandas activas + compresor + limitador en `< 15 %` de tiempo real (`< 9000 ms` de CPU), cero NaN/Inf y picos estrictamente `<= −0,5 dBFS` (`0.9440609`).
- **Pruebas físicas pendientes (requieren hardware real del propietario):**
  - Cambio en vivo entre altavoz, auriculares con cable, Bluetooth y USB DAC físico.
  - Verificación auditiva y de conmutación en Bit-Perfect / Direct USB / Hi-Res exclusivo con DAC físico.
  - Actualización in-place sobre la APK oficial actualmente instalada en el dispositivo del propietario.

## 6. Procedimiento de reversión

1. Revertir el commit de `feat/mornye-equalizer-migration` (o no fusionar el PR).
2. Las claves legadas `equalizer_enabled`, `equalizer_mode`, `equalizer_tone_x`, `equalizer_tone_y`, `equalizer_focused`, `equalizer_balance` y `equalizer_bands` **no se eliminaron** de `SharedPreferences`, por lo que una versión anterior de Aurelis Music recupera automáticamente la configuración previa sin pérdida de datos.
