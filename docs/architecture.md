# Arquitectura del repositorio

Aurelis Music es un monorepo organizado por dominios. Los módulos Gradle permanecen en la raíz
por convención de Android/Gradle (`settings.gradle.kts` los referencia por nombre).

```
/
├─ app/                  Aplicación Android (Kotlin, Compose, JNI/C++)
├─ shared/               Módulo Gradle compartido (KMP)
├─ sharedUi/             UI compartida (Compose Multiplatform)
├─ stream-intelligence/  Módulo Gradle de inteligencia de streaming
├─ wearos/               Protocolo y app Wear OS
├─ native/               Código nativo y dependencias
├─ web/                  Aplicación web (Vite + React + TypeScript)
├─ ml/
│  ├─ training/                Entrenamiento y evaluación
│  ├─ unified-intelligence/    Destilación del modelo unificado
│  └─ operations-intelligence/ Inteligencia operativa
├─ tools/                Scripts de build, verificación y pruebas
├─ docs/                 Documentación de Aurelis Music
└─ .github/              Workflows de CI Android y CODEOWNERS
```

La infraestructura backend se mantiene en el repositorio privado independiente
`ed0668822/Aurelis-Platform`:
```
Aurelis-Platform/
├─ cloudflare/
│  ├─ presence/
│  └─ listening-rooms/
├─ render/
│  └─ listening-rooms/
├─ vercel/
│  └─ control-center/
├─ github/
│  └─ workflows/
└─ documentation/
```

## Reglas
- La infraestructura backend vive en el repositorio privado `ed0668822/Aurelis-Platform`; no dupliques servicios aquí.
- Los módulos Gradle nuevos se declaran en `settings.gradle.kts`.
- Al mover rutas, actualizar también los filtros `paths:` y los pasos `run:` de `.github/workflows/`.
- `docs/asi/` no se mueve sin actualizar CI y `stream-intelligence/tools/final_readiness.py`.
- `services/vercel-control-center/operations-intelligence/` es una copia autocontenida que
  usa el despliegue de Vercel; no depende de `ml/operations-intelligence/`.
