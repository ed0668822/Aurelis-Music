# Aurelis Intelligence · Liquid Glass Refinement

Base de trabajo: `main`, `f2b35b74`. Los cambios están en el checkout local.

| Fase | Bloques y cambios | Comprobaciones y defectos corregidos |
| --- | --- | --- |
| Sistema visual | A01–A03. `SettingsSheet`, `SettingsPresentation`, `IntelligenceSettingsContent`, `IntelligenceControlPanel`, `TopFadeBlur` | Cuatro destinos, scroll por destino, retorno al origen, una sola barra y cabecera con estado observable. El texto largo puede ocupar más de una línea. |
| Resumen y actividad | A04–A06. `IntelligenceControlPanel`, `IntelligenceModelCard`, `StreamIntelligenceStatusCard`, `MainActivity`, `TrackAnalyzer`, `AndroidFusionCore` | Contadores con alcance, estados por proveedor, respaldo observado y tarjetas técnicas expandibles. Se separaron la duración del análisis acústico, el tiempo de operación de Fusion Core y la latencia de inferencia aislada. Esta última se muestra como no disponible. |
| Perfil y memoria | A07–A08. `IntelligenceSettingsContent`, `SettingsSheet` | Foto y preferencias existentes, periodos y géneros de Replay, fuentes de memoria identificadas y confirmación de borrado local conservada. |
| Controles y recursos | A09–A10. `IntelligenceControlPanel`, `IntelligenceModelCard` | Controles vinculados a los setters persistentes. Se distinguieron los hilos, CPU y PSS de la app, las reservas de cómputo y la memoria exclusiva de IA. El monitor se suspende fuera de la vista y en segundo plano. |
| Materiales y movimiento | A11–A13. Componentes anteriores | Superficies Liquid Glass ligeras, borde progresivo limitado al contenido y navegación adaptable a texto ampliado. Movimiento condicionado por actividad, visibilidad y ajustes. |
| Validación | A14–A16. `studio_refinement.xml`, `LocaleStringsTest`, `SettingsNavigationInstrumentedTest` | Se prepararon comprobaciones de navegación, expansión, recreación de actividad y persistencia del diagnóstico ASI para el flujo Android existente. |

## Verificaciones locales

- Se comprobaron 11 catálogos de Studio en 20 variantes, las referencias nuevas a recursos y la sintaxis Kotlin de los 13 archivos modificados.
- Pasaron las cuatro pruebas de esquema ASI y la prueba de validación de telemetría.
- Coinciden el tamaño y SHA-256 del AIP publicado, el SHA-256 del ranker aprobado y el tamaño y SHA-256 del asset ASI descomprimido.
- `stream-intelligence/tools/final_readiness.py` detecta ocho diferencias entre el commit base y su referencia protegida histórica. Se reprodujo sobre `HEAD` y los ocho archivos se conservan idénticos en el checkout.

## Pendiente

- Compilación Android, pruebas instrumentadas y verificación del APK empaquetado. El flujo Android de GitHub Actions queda sin iniciar para estos cambios.
- Renderizado visual, TalkBack, RTL, texto ampliado, claro/oscuro/AMOLED, estabilidad durante la reproducción y medición de rendimiento en 60, 90 y 120 Hz. Este entorno no tiene emulador ni dispositivo Android disponible.

## F01–F08 · Instalación de Fusion Core

- La APK Release publicada conservaba la biblioteca Zstandard ARM64, pero su DEX carecía de `ZstdInputStreamNoFinalizer.srcPos:J`. La JVM reprodujo `java.lang.NoSuchFieldError` en `initDStream` con la misma biblioteca. El logcat del emulador disponible carecía de entradas `AurelisAip`.
- Se conservaron los campos JNI con R8 y se agregó una comprobación de los campos y las bibliotecas ARM64 en la verificación del APK firmado. Esa comprobación rechaza la Release anterior por `srcPos`.
- La instalación lee el AIP integrado sin guardar una segunda copia y valida el SHA-256 del archivo y del manifiesto de sumas. Usa un destino temporal privado, conserva una instalación anterior verificable y registra la etapa y la excepción para el reintento.
- Verificado localmente: tamaño y SHA-256 del AIP, Zstandard/TAR, manifiesto con 55.881.316 parámetros, diez grafos ONNX e inferencia de referencia EQ. Pasaron la compilación Kotlin dirigida y las pruebas JVM de instalación limpia, actualización, reverificación y recuperación tras corrupción o extracción interrumpida.
- Pendiente: generar y comprobar la APK Release corregida y ejecutar las pruebas instrumentadas en Android ARM64. Publicar a `main` iniciaría el flujo de compilación.
