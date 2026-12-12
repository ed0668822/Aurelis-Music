<!-- SPDX-FileCopyrightText: © 2026 Aurelis -->

<div align="center">

# Aurelis Music

### Cliente de YouTube Music para Android con IA 100% local

**Tu música. Tu IA. Nada de tu historial sale de tu teléfono.**

Explora y reproduce YouTube Music con una app propia: mezcla canciones como un DJ (AutoMix), muestra letras palabra por palabra y aprende tus gustos sin enviar tu historial a la nube. También reproduce tu música local.

*YouTube Music client for Android with 100% on-device AI: DJ-style AutoMix, word-by-word synced lyrics and private, local recommendations.*

<p align="center">
  <a href="https://github.com/ed0668822/Aurelis-Music/releases/latest"><b>⬇️ Descargar el APK</b></a> ·
  <a href="#preguntas-frecuentes">Preguntas frecuentes</a> ·
  <a href="#english-summary">English</a>
</p>

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![arm64-v8a](https://img.shields.io/badge/ABI-arm64--v8a-blue)
![IA local](https://img.shields.io/badge/IA-100%25%20local-8A2BE2)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-4285F4)
![Licencia](https://img.shields.io/badge/Licencia-GPL--3.0-green)

<p align="center">
  <a href="#por-qué-probar-aurelis-music">Por qué probarlo</a> ·
  <a href="#qué-es-aurelis-music">Qué es</a> ·
  <a href="#características-principales">Características</a> ·
  <a href="#aurelis-unified-intelligence">Inteligencia Local</a> ·
  <a href="#arquitectura-y-motor-de-audio">Arquitectura</a> ·
  <a href="#download">Descarga</a> ·
  <a href="#build-from-source">Compilar</a> ·
  <a href="#privacidad-y-seguridad">Privacidad</a> ·
  <a href="#license">Licencia</a>
</p>

</div>

---

## Por qué probar Aurelis Music

- 🧠 **IA que aprende de ti sin espiarte.** Recomendaciones, Inicio, búsqueda y AutoPlay se calculan en tu teléfono con tus propias reproducciones. Tu historial musical no se envía a ningún servidor.
- 🎚️ **Control total del sonido.** Ecualizador de 7 bandas, normalización de volumen, fundido cruzado y audio espacial.
- 🎛️ **AutoMix: las canciones se funden como en una sesión de DJ.** Alinea tempo (BPM), compás y energía para que no haya silencios bruscos entre pistas.
- 🎤 **Letras palabra por palabra.** Sincronizadas en tiempo real y buscadas en varios proveedores; la app usa el que responde mejor.
- 🎁 **Replay estilo resumen anual.** Tus canciones, artistas, álbumes y géneros más escuchados, calculados en tu dispositivo y listos para compartir como imagen.
- 👯 **Escuchar juntos.** Crea una fiesta con un código o un QR y escuchen lo mismo al mismo tiempo, hasta 10 personas.
- ✨ **Diseño que se siente premium.** Material 3, tema AMOLED y efecto refractivo Liquid Glass en Android 12+.
- 🔓 **Software libre.** Código abierto bajo GPL y sin cuentas obligatorias.

---

## Qué es Aurelis Music

**Aurelis Music** es un reproductor y centro de descubrimiento musical para Android diseñado bajo un principio claro: **una experiencia de YouTube Music a tu medida, personalización inteligente y privacidad absoluta sin depender de servidores externos**.

Combina tu biblioteca local, streaming multi-proveedor, letras sincronizadas palabra por palabra, transiciones armónicas **AutoMix**, ecualización avanzada y un motor de inteligencia artificial (**Aurelis Unified Intelligence**) que corre íntegramente en tu teléfono sin conexión, sin enviar tu historial musical y sin cuentas obligatorias.

### ¿Para qué sirve?
- **Escuchar YouTube Music y tu colección local**: explora YouTube Music y reproduce archivos locales (`FLAC`, `ALAC`, `WAV`, `OPUS`, `AAC`, `MP3`) y fuentes en línea en segundo plano con un motor DSP nativo en C++.
- **Descubrir y ordenar música automáticamente**: personaliza **Inicio (Home)**, **Explorar**, **Búsqueda**, **Biblioteca** y **AutoPlay** analizando el sonido real de cada pista (tempo, energía, actividad vocal y vectores acústicos de 256 dimensiones).
- **Mezclar canciones como un DJ (AutoMix)**: alinea tempo (BPM), compás y energía para fundir pistas de forma fluida sin silencios bruscos.
- **Obtener siempre la mejor fuente de música y letras**: evalúa en tiempo real la latencia y tasa de éxito de cada proveedor para elegir automáticamente la ruta más rápida y estable.

---

## Características Principales

| Categoría | Capacidades |
| :--- | :--- |
| **Motor de Audio y DSP** | • Ecualizador de **7 bandas** con panel táctil dinámico (*Tone Pad*), balance estéreo y audio espacial.<br>• **AutoMix** con detección de BPM, envolvente energética y fundido cruzado inteligente (*Smart Crossfade*).<br>• Salto automático de silencios (*Skip Silence*), normalización y temporizador de apagado. |
| **Biblioteca y Exploración** | • Organización por canciones, álbumes, artistas, carpetas, géneros y listas de reproducción.<br>• Detección de pistas duplicadas, respaldo/restauración e integración con archivos en la nube.<br>• Búsqueda híbrida instantánea ordenada por afinidad acústica e historial local. |
| **Letras Sincronizadas** | • Letras sincronizadas por línea y palabra por palabra en tiempo real.<br>• Enrutamiento dinámico entre múltiples proveedores (**LyricsPlus**, **BetterLyrics**, **LRCLib**, **Musixmatch**, **Genius**, **KuGou**, **SimpMusic**, **Paxsenix**). |
| **Diseño y Experiencia** | • Interfaz moderna en **Jetpack Compose (Material 3)** con temas Claro, Oscuro y **AMOLED puro**.<br>• Efecto refractivo **Liquid Glass** (Android 12+) y carátulas reactivas al color de cada álbum. |

---

## Aurelis Unified Intelligence

A diferencia de los reproductores tradicionales que envían tus hábitos a la nube, **Aurelis Music** integra un cerebro unificado que aprende y decide **100% dentro de tu dispositivo**:

1. **Fusion Core 2.0 (ONNX Runtime ARM64)**:
   - Extrae firmas acústicas de **256 dimensiones** directamente del audio usando espectrogramas Log-Mel en C++ NDK y modelos ONNX verificados con hash criptográfico **SHA-256** antes de abrir sesión.
2. **Perfil Acústico Multi-Prototipo y Red Neuronal Local (`ARE Neural v3`)**:
   - Modela gustos diversos simultáneamente (por ejemplo, música ambiental y electrónica a la vez sin que se anulen entre sí) y entrena una red neuronal compacta en memoria usando únicamente tus reproducciones, favoritos y saltos.
3. **Aurelis Stream Intelligence (ASI)**:
   - Mide latencia EWMA, estabilidad y calidad de cada proveedor de música (`InnerTubeX`, `NewPipe`, fuentes locales) y de cada proveedor de letras para seleccionar siempre el mejor proveedor disponible.
4. **Intelligence Studio (Centro de Control Transparente)**:
   - Panel de control empresarial dentro de la app que muestra en vivo los 9 subsistemas conectados (**Home**, **Explore**, **Search**, **Library**, **AutoPlay**, **AutoMix**, **Proveedores de Música**, **Proveedores de Letras** y **Audio/EQ**), el uso de hilos de CPU (limitado a `≤ 4` hilos y `≤ 2` durante reproducción para proteger el audio) y un interruptor maestro inmediato.

---

## Arquitectura y Motor de Audio

```text
┌──────────────────────────────────────────────────────────────────────┐
│                        Aurelis Music (Android)                       │
├──────────────────────┬───────────────────────┬───────────────────────┤
│   UI & Experiencia   │  Unified Intelligence │   Motor Audio & DSP   │
│  Jetpack Compose M3  │  AurelisUnifiedIntel  │   Media3 / ExoPlayer  │
│  Liquid Glass Shader │  Fusion Core 2.0 ONNX │   C++ NDK Mel / DSP   │
│  Intelligence Studio │  ARE Neural v3 + ASI  │   7-Band EQ & AutoMix │
└──────────────────────┴───────────────────────┴───────────────────────┘
```

- **Prioridad absoluta al audio**: todas las tareas de análisis e inferencia ceden prioridad al hilo de reproducción; si el dispositivo entra en presión térmica o de memoria, la IA reduce sus hilos automáticamente o recurre a reglas deterministas instantáneas.
- **Destilación reproducible (`ml/unified-intelligence/`)**: incluye un pipeline en Python para entrenamiento y evaluación sin costo (`$0` CPU) con validación cruzada sin fugas de datos (*leakage-free*) por artista y álbum.

---

## Download

El APK estándar está compilado para dispositivos **ARM de 64 bits (`arm64-v8a`)** con **Android 8.0 (API 26) o superior**.

1. Abre la sección de [GitHub Releases](https://github.com/ed0668822/Aurelis-Music/releases) y descarga el archivo `.apk` más reciente desde **Assets**.
2. Abre el APK en tu dispositivo Android y sigue las instrucciones de instalación.
3. Concede permiso de lectura de archivos de audio cuando la aplicación lo solicite para indexar tu biblioteca local.

---

## Preguntas frecuentes

**¿Qué es Aurelis Music?**
Un cliente de YouTube Music para Android con AutoMix, letras sincronizadas y una IA que corre por completo en tu teléfono. También reproduce tu música local.

**¿Necesito una cuenta para usarlo?**
No. Puedes omitir el inicio de sesión y usar tu música local. Iniciar sesión en YouTube Music es opcional y sirve para traer tu biblioteca y listas.

**¿Mis datos de escucha salen del teléfono?**
Tu historial musical, tus vectores acústicos y tus preferencias se quedan en el dispositivo. Los envíos de datos de uso y presencia son opciones aparte que tú decides activar en Ajustes.

**¿Funciona sin internet?**
Sí, con tu música local y con la IA, que no depende de la nube. El streaming y las letras en línea sí necesitan conexión.

**¿Qué formatos de audio reproduce de mi música local?**
FLAC, ALAC, WAV, OPUS, AAC y MP3.

**¿En qué teléfonos funciona?**
El APK estándar es para Android 8.0 (API 26) o superior en dispositivos ARM de 64 bits (`arm64-v8a`).

**¿Cómo funciona AutoMix?**
Analiza el tempo (BPM), el compás y la energía de cada canción y prepara la transición para que una pista se funda con la siguiente sin cortes.

**¿Puedo escuchar música con mis amigos a la vez?**
Sí. Con *Escuchar juntos* creas una fiesta con un código o un QR y todos oyen lo mismo en sincronía.

**¿Cómo instalo la app?**
Descarga el `.apk` desde [Releases](https://github.com/ed0668822/Aurelis-Music/releases/latest), ábrelo en tu Android y concede el permiso de audio cuando lo pida.

**¿Es de código abierto?**
Sí, se distribuye con licencia GPL y puedes compilarlo tú mismo (ver [Build from source](#build-from-source)).

---

## English summary

**Aurelis Music** is a local-first YouTube Music client and music player for Android. It also plays your local files (FLAC, ALAC, WAV, OPUS, AAC and MP3), blends tracks like a DJ with **AutoMix**, shows word-by-word synced lyrics and personalizes Home, Search and AutoPlay with an **on-device AI** (Unified Intelligence). Your listening history stays on your phone, and no account is required. Download the latest APK from [Releases](https://github.com/ed0668822/Aurelis-Music/releases/latest) (Android 8.0+, arm64-v8a).

---

## Build from source

### Requisitos previos
- **JDK 17**
- **Android SDK** (API 35) + **Android NDK** (para el motor nativo C++ de análisis acústico)

### Compilación con Gradle
```bash
# Clonar el repositorio
git clone https://github.com/ed0668822/Aurelis-Music.git
cd Aurelis-Music

# Compilar APK de desarrollo (Debug)
./gradlew assembleDevDebug

# Ejecutar pruebas unitarias y validación del pipeline de IA
./gradlew testDevDebugUnitTest
python3 -m unittest discover -s ml/unified-intelligence -p "test_*.py" -v
```

---

## Privacidad y Seguridad

- **100% Local-First**: tu historial de escucha, vectores acústicos y preferencias nunca salen de tu teléfono.
- **Cero PII / Cero Tokens en estadísticas**: el enrutador de proveedores (ASI) solo almacena métricas agregadas de latencia y éxito por ruta; jamás guarda cookies, tokens de sesión ni identificadores personales.
- **Integridad verificada**: ningún modelo neuronal se carga sin validar antes su firma **SHA-256** y dimensiones de tensor esperadas.
- **Control total del usuario**: puedes pausar la personalización o borrar toda la memoria aprendida con un solo toque desde **Aurelis Intelligence Studio**.

---

## Contributing

Estructura del repositorio: [docs/architecture.md](docs/architecture.md) · Guía: [CONTRIBUTING.md](CONTRIBUTING.md) · Kit de marca y marketing: [docs/MARKETING.md](docs/MARKETING.md)

Las contribuciones son bienvenidas. Para proponer una mejora o corrección:

1. Abre un *Pull Request* explicando claramente el cambio realizado y cómo lo probaste.
2. Si modificas la interfaz visual, adjunta capturas de pantalla e indica la versión de Android utilizada.
3. Si agregas cadenas en `Intelligence Studio`, verifica la consistencia de traducciones con `python3 tools/verify_studio_locales.py`.

---

## Aviso legal

Aurelis Music es un proyecto independiente y no está afiliado, respaldado ni patrocinado por Google ni por YouTube. "YouTube" y "YouTube Music" son marcas de sus respectivos propietarios y se mencionan solo para describir la compatibilidad.

---

## Credits

Desarrollado por el equipo y colaboradores de **Aurelis**. Construido sobre tecnologías abiertas de Android Jetpack, Media3, ONNX Runtime y C++ NDK.

---

## License

Copyright © 2026 Aurelis.

Aurelis Music se distribuye bajo la licencia [GNU General Public License, version 3 only](LICENSE) (`GPL-3.0-only`). Los archivos y componentes que incluyen sus propios avisos de licencia permanecen sujetos a dichos términos.
