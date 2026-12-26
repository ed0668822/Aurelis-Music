# Aurelis Liquid Glass

## 1. Auditoría técnica

Base revisada `b9d6c10a29c38820ef04e181c363585bbfe08528`. Replay [#104](https://github.com/ed0668822/Aurelis-Music/pull/104) y Crimson [#105](https://github.com/ed0668822/Aurelis-Music/pull/105) ya están integrados. Las ejecuciones Android [51897442283](https://github.com/ed0668822/Aurelis-Music/actions/runs/51897442283) y [51904473408](https://github.com/ed0668822/Aurelis-Music/actions/runs/51904473408) completaron cinco trabajos cada una. La ejecución posterior de la base se consulta [por separado](https://github.com/ed0668822/Aurelis-Music/actions/runs/51906326787).

- En `MainActivity.kt`, la condición `songMenuOrigin == null && menuFromPlayer` separa el menú del reproductor. El ancla es `songMenuAnchor`. Conservar la selección entre `livePlayerBackdrop` y `playerBackdrop` y sus fuentes de captura.
- En `IosMenu.kt`, el panel de 256 dp usa desenfoque de 24 dp, escalado uniforme, resorte sin rebote y cierre normal de 170 ms. Cambiar sus valores globales afectaría a otros menús. Introducir una variante explícita para la superficie emergente y conservar el comportamiento predeterminado.
- En `SongActionsMenu.kt`, reutilizar acciones rápidas, navegación y estados de carga. Mantener las funciones adicionales y la disponibilidad de acciones según los metadatos.
- Referencias de [Mornye](https://github.com/mornyeapp/Mornye/tree/a9aeac6a7647531c7e54801dfbf4853718510dc4/lib) en `screens/now_playing_screen.dart`, `widgets/mornye_context_menu.dart` y `theme/app_motion.dart`. Implementar el comportamiento en Compose. Los parámetros de Flutter requieren calibración visual.

## 2. Implementación en el PR #106

**Límite obligatorio.** Conservar íntegro el reproductor expandido, incluido el fondo Liquid Glass, sus colores, degradados, desenfoque, carátula, tipografía, disposición, botones, barras de progreso y volumen y animaciones actuales. Solo cambia el menú superpuesto de los tres puntos. El botón sirve de ancla y conserva su aspecto. No modificar el fondo para simular el cristal del menú.

1. Abrir hacia arriba cuando haya espacio. Medir el contenido una vez y animar el contorno y el recorte sin estirar los textos. Usar como referencia un ancho máximo de 280 unidades lógicas, radio 28, retraso horizontal del 8 %, resorte nominal de 480 ms con rebote 0,22 y cierre de 240 ms. Ajustar a pantalla, márgenes y escala de texto.
2. Separar el tinte y borde del panel de la fuente visual. Respetar movimiento reducido, desenfoque reducido, modo de rendimiento y versiones sin refracción. Permitir invertir el movimiento sin saltos ni pulsaciones accidentales.
3. Tras validar la primera superficie, extender el estilo a menús contextuales, navegación general, minirreproductor y diálogos. Aislar cualquier estilo compartido que alcance al reproductor expandido.

La variante del reproductor se activa solo en la llamada a `IosMenuPopover` del reproductor. El recorte animado de las filas y la superficie de refracción comparten los mismos límites. Se conserva la captura estática o dinámica existente. La portada se abre en un diálogo separado y la selección de versos envía una solicitud a `AndroidLyricsShareSheet`. El selector del menú usa la letra original, sin traducciones.

Las pulsaciones prolongadas conservan la previsualización. La navegación y las dos variantes del minirreproductor conservan sus gestos. Se aplica la entrada de cristal a los diálogos de artista, información de canción, idioma, traducción, fuentes de letras, disposición de inicio y actualización.

## 3. Criterios de validación

- Comparar con la misma portada, tema y posición de reproducción antes de abrir y después de cerrar. Usar Back in Black como referencia visual. Fuera de la superficie y su sombra deben conservarse el fondo y los controles, descontando el avance natural de la reproducción.
- Revisar apertura, cierre, interrupción, gesto de volver, texto ampliado, fondo estático y animado. Comparar el movimiento con una grabación de referencia antes de afirmar equivalencia.
- Seguir `AGENTS.md`. Consolidar la implementación en este PR y validar el SHA final con una sola ejecución de `.github/workflows/android.yml`. La rama no figura en los filtros de push actuales. Comprobar si ya existe una ejecución antes de iniciarla manualmente. Revisar los cinco trabajos y los artefactos de ambas ABI. No modificar los flujos ni fusionar desde esta fase.
