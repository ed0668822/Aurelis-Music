---
trigger: always_on
---

# Compilación Android unificada

Usa exclusivamente `.github/workflows/android.yml` para validar entregas Android, salvo instrucción expresa del propietario.

- Consolida los cambios antes del envío y usa una sola ejecución de Android por entrega. Si el push ya la inició, consulta esa ejecución. Evita disparar otra manualmente.
- Mantén los cinco trabajos habituales en la misma ejecución. Conserva las dos APK Release firmadas e independientes para `arm64-v8a` y `armeabi-v7a`, la APK Debug ARM64 y las verificaciones existentes de B13 y audio Android 15.
- No añadas pruebas, matrices de dispositivos, flujos temporales ni compilaciones paralelas independientes sin petición expresa. No omitas verificaciones existentes para obtener un resultado verde.
- Si un fallo transitorio requiere repetir un trabajo, usa la misma ejecución y repite solo los trabajos fallidos. Si hace falta corregir código, agrupa las correcciones y valida el nuevo commit con Android.
- Comprueba el SHA, el resultado de cada trabajo y los dos artefactos Release antes de declarar éxito. Enlaza la ejecución y entrega un único resumen. No publiques versiones ni fusiones ramas sin autorización.
