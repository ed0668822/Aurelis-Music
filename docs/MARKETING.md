<!-- SPDX-FileCopyrightText: © 2026 Aurelis -->

# Aurelis Music: kit de marca y marketing

Este documento reúne los textos listos para publicar y la estrategia de posicionamiento. Todo lo que afirma debe seguir siendo cierto en la app; revísalo en cada versión.

## 1. Posicionamiento

- **Qué es:** un cliente de YouTube Music para Android con una IA que aprende de ti **dentro de tu teléfono**. También reproduce música local.
- **Promesa única:** recomendaciones, mezclas y letras inteligentes sin enviar tu historial musical a ningún servidor.
- **Eslogan:** *Tu música. Tu IA. Nada de tu historial sale de tu teléfono.*
- **Para quién:** quien usa YouTube Music y quiere una app más personal, con AutoMix, letras palabra por palabra y recomendaciones privadas.
- **Regla de nombre:** escribir siempre **Aurelis Music** (o **Aurelis** cuando el contexto ya lo aclara). Nunca en minúscula ni con variantes.

### Qué NO afirmar

No prometer audio Hi-Fi, lossless, "audiófilo" ni "alta fidelidad": la app no garantiza esa calidad de forma comprobada. Sí es correcto decir qué formatos reproduce de la música local (FLAC, ALAC, WAV, OPUS, AAC y MP3) y qué controles de sonido ofrece (ecualizador de 7 bandas, normalización de volumen, fundido cruzado). Si más adelante se verifica la calidad sin pérdida de alguna fuente, se puede añadir con la prueba a la vista.

### Marcas de terceros

"YouTube" y "YouTube Music" son marcas de Google. Úsalas solo para describir la compatibilidad ("cliente de YouTube Music"), nunca dentro del nombre de la app ni del logotipo, e incluye siempre el aviso de que Aurelis Music no está afiliado a Google ni a YouTube (ya está en el README). Las tiendas suelen rechazar nombres que incluyan marcas ajenas.

### Aviso de colisión de nombre

"Aurelis" se parece a otras apps de música (por ejemplo "Auralis" en Google Play, "Aurora Music Player" y "AuraMusic"). Para no mezclarse con ellas en las búsquedas:

1. Usar siempre el nombre completo con el descriptor: **Aurelis Music: Música con IA**.
2. Repetir los diferenciadores (cliente de YouTube Music, IA local, AutoMix) junto al nombre.
3. Antes de registrar el nombre en tiendas o como dominio, comprobar marca y disponibilidad.

## 2. Textos listos para publicar

### Nombre en tiendas (máx. 30 caracteres)

`Aurelis Music: Música con IA`

### Descripción corta (máx. 80 caracteres)

- ES: `Cliente de YouTube Music con IA que aprende de ti, sin nube ni cuentas.`
- EN: `YouTube Music client with on-device AI. No cloud, no account needed.`

### Descripción larga (ES)

> **YouTube Music, con una IA que vive en tu teléfono.**
>
> Aurelis Music es un cliente de YouTube Music para Android que aprende tus gustos sin enviar tu historial musical a ningún servidor. También reproduce tu música local.
>
> **Por qué te va a gustar**
> - AutoMix: las canciones se funden como en una sesión de DJ, alineadas por tempo, compás y energía.
> - Letras palabra por palabra, sincronizadas en tiempo real.
> - IA local: Inicio, búsqueda y AutoPlay que se adaptan a ti sin salir de tu teléfono.
> - Control del sonido: ecualizador de 7 bandas, normalización de volumen y fundido cruzado.
> - Replay: tus canciones, artistas y géneros más escuchados, listos para compartir.
> - Escuchar juntos: una fiesta con código o QR para oír lo mismo con tus amigos.
> - Diseño Material 3 con tema AMOLED y efecto Liquid Glass.
>
> Sin cuentas obligatorias. Software libre. Aurelis Music no está afiliado a Google ni a YouTube.

### Long description (EN)

> **YouTube Music, with an AI that lives on your phone.**
>
> Aurelis Music is a YouTube Music client for Android that learns your taste without sending your listening history to any server. It also plays your local music.
>
> - AutoMix: tracks blend like a DJ set, aligned by tempo, bar and energy.
> - Word-by-word synced lyrics.
> - On-device AI: Home, search and AutoPlay adapt to you without leaving your phone.
> - Sound controls: 7-band equalizer, loudness normalization and crossfade.
> - Replay: your top songs, artists and genres, ready to share.
> - Listen together: a party with a code or QR so everyone hears the same thing.
> - Material 3 design with AMOLED theme and Liquid Glass.
>
> No account required. Free software. Aurelis Music is not affiliated with Google or YouTube.

## 3. Ficha del repositorio en GitHub

**About / Description** (copiar tal cual):

`Cliente de YouTube Music para Android con IA 100% local: AutoMix tipo DJ, letras palabra por palabra y recomendaciones privadas. Kotlin + Jetpack Compose.`

**Topics** (añadir todos):

`android` `music-player` `android-music-player` `youtube-music` `youtube-music-client` `kotlin` `jetpack-compose` `material3` `automix` `synced-lyrics` `on-device-ai` `local-first` `privacy` `onnx` `media3` `exoplayer` `open-source`

**Social preview** (imagen de 1280×640): captura del reproductor con Liquid Glass, el eslogan y el nombre completo.

## 4. Plantilla de título para Releases

`Aurelis Music vX.Y: <novedad principal> | Cliente de YouTube Music con IA local para Android`

Cada release debe incluir: qué hay de nuevo en 3 a 5 viñetas con el beneficio para el usuario, enlace directo al APK, requisitos (Android 8.0+, arm64-v8a) y la sección de preguntas frecuentes.

## 5. Bucles de crecimiento dentro de la app

1. **Replay compartible:** añadir a la imagen exportada una marca discreta "Hecho con Aurelis Music" y el enlace de descarga.
2. **Escuchar juntos:** el enlace o QR de invitación debe llevar a la página de descarga cuando el invitado no tiene la app.
3. **Pantalla de bienvenida:** abrir con el diferenciador (IA que aprende de ti, solo en tu teléfono) antes de pedir cualquier dato.

## 6. Página web (GitHub Pages) con datos estructurados

Título sugerido: `Aurelis Music: cliente de YouTube Music para Android con IA local`

Meta descripción (≤ 160 caracteres): `Descarga Aurelis Music: cliente de YouTube Music con AutoMix tipo DJ, letras palabra por palabra e IA que aprende de ti sin enviar tu historial a la nube.`

```html
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareApplication",
  "name": "Aurelis Music",
  "applicationCategory": "MultimediaApplication",
  "operatingSystem": "Android 8.0+",
  "description": "Cliente de YouTube Music para Android con IA 100% local, AutoMix y letras palabra por palabra.",
  "downloadUrl": "https://github.com/ed0668822/Aurelis-Music/releases/latest",
  "codeRepository": "https://github.com/ed0668822/Aurelis-Music"
}
</script>
```

## 7. Dónde publicar

- GitHub Releases (principal) y GitHub Pages.
- IzzyOnDroid y F-Droid, donde la comunidad de software libre y privacidad busca clientes alternativos.
- Comunidades de Android y de YouTube Music (por ejemplo r/androidapps): mostrar AutoMix, letras y la IA local con capturas o un vídeo corto, sin spam.

## 8. Pendiente que no se puede hacer desde el repositorio

- Pegar la descripción y los topics en la ficha de GitHub (Settings del repo).
- Subir la imagen de social preview.
- Unificar en `strings.xml` (todos los idiomas) las menciones en minúscula "aurelis" de los textos de actualización.
