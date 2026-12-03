# Aurelis Intelligence: local decisions

These rules run in code, not in a chatbot prompt. The user's choices and the
feature's normal fallback always take precedence over a learned preference.

| Feature | Instruction | Boundary |
| --- | --- | --- |
| Inicio | Recommend positively supported tracks and add variety among close matches. Exclude explicit dislikes from personalized genre mixes. | Never label an ordinary fallback as learned. Keep existing online opt-in. |
| Explorar | Rank only matched genres with evidence, and cap votes per artist so one big discography cannot dominate. | No invented genres, substring guesses, or new metadata requests. Retain normal Explore when no learned genre matches. |
| Búsqueda | Priorizar coincidencias de texto y usar preferencias locales para ordenar canciones de relevancia similar. | Conservar el resultado destacado, las categorías y el catálogo elegido. Personalizar YouTube solo con descubrimiento en línea activado. |
| AutoPlay | Rotate through bounded windows of the local library; keep room for recently added songs, the seed artist and playlist tracks. | Check permission and presence. Score only a bounded pool and never reorder the listener's queue. |
| AutoMix | Apply a bounded fader adjustment when the planner approves a beat-locked, low-vocal-conflict blend. Apply less as beat confidence falls or voices overlap. | Do not change cue, tempo, timing, phase, filters or the chosen next track. If uncertain, use the planner's original envelope. |
| Letras | Compare enabled sources already running. Favor reliable timing and trustworthy exact-recording matches; give better timing a bounded grace period. | Manual choices and synced embedded lyrics take precedence. Do not activate sources automatically or invent timestamps. |

The preference and acoustic models fit on one low-priority worker, not in
the recommendation request. Reads use the last compatible model, or existing
signals until it is ready. Clearing or pausing the profile invalidates old
weights; a completed fit cannot publish across that boundary. Power-save,
low-memory or severe thermal status can suppress new fitted-model work.

This release does not add a new timbre/instrument encoder, any paid server,
a language model, or a policy that changes permissions or shares listening data.


## Studio y panel de control

El modelo acústico aprobado produce vectores de audio para comparar grabaciones. Inicio,
las recomendaciones, AutoPlay y la búsqueda combinan las señales disponibles con el
perfil de gustos. AutoMix mantiene sus comprobaciones de ritmo y voces. La aplicación
ordena la búsqueda por texto y evalúa letras por coincidencia de grabación y sincronía.

Android ofrece **Compartir diagnósticos de Intelligence** en **Tus datos**. Este
permiso y la presencia en vivo habilitan el envío de contadores. El Worker de presencia
deduplica por instalación dentro de intervalos de 15 minutos y envía los totales a
`/api/intelligence-reports` en el panel actual. Los mensajes contienen contadores y
códigos técnicos. Los totales de uso representan a los dispositivos que participan.
La latencia y los recursos quedan sin muestra mientras la pasarela no los mida.

El Worker requiere el secreto de servidor `INTELLIGENCE_REPORT_TOKEN` con el mismo
valor configurado en el receptor de Vercel. El token se guarda en cada servicio. Tras
publicar el Worker verificado por GitHub Actions, la sección Intelligence del panel
muestra el primer intervalo cerrado que reciba muestras de una app participante.
