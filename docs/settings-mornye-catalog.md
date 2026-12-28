# Ajustes Mornye y catálogo JioSaavn

Referencia visual: [Mornye](https://github.com/mornyeapp/Mornye/tree/f302810908ccfa5abc1a01509fe33a56bf2438fe), LGPL-3.0-only (adaptación nativa en Compose, sin Flutter). Se conservan las preferencias, rutas funcionales y acento de Aurelis.

- `SettingsPresentation.kt`: material, tipografía, tarjetas, encabezado y scroll común. `SettingsSheet.kt`: agrupación de categorías, Apariencia, Playback y Tipografía; búsqueda y acciones conservadas.
- `MainActivity.kt`: integra Sources, cuenta, Discord, ecualizador/presets y Wear OS en la hoja solo desde Ajustes. Los selectores de idioma/letras usan el tema de Ajustes solo allí; las entradas desde el reproductor mantienen su comportamiento previo.
- `IntelligenceCompatComponents.kt`, `IntelligenceExecutiveTheme.kt`: mismos tokens de Ajustes; no se cambian modelos ni lógica.
- `SourceRegistry.kt`, `SourceKind.kt`, `JioSaavnSource.kt`, `SourcesScreen.kt`: JioSaavn se ofrece apagado por defecto y con consentimiento nuevo. La opción habilita exclusivamente un enlace al catálogo público oficial; API autorizada para búsqueda interna no acreditada. No participa en resolución, precarga, coincidencias, reproducción o descarga. Se retira el antiguo cliente de red privado. No se borra historial ni cachés del usuario.

Validación: CI Android unificada (B13, Debug, ambas Release y audio Android 15) sobre el SHA publicado; las pruebas de `SourcesTest` y `AudioQualityCeilingTest` cubren opt-in y exclusión de audio. Comparar visualmente las subpantallas con Mornye en dispositivo físico, temas claro/oscuro/AMOLED y texto ampliado. Reversión: revertir el commit de la rama, no limpiar datos ni cambiar firma/paquete. El vidrio líquido global y reproductor permanecen fuera de alcance.
