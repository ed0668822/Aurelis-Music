# P7 · Preparación de validación y reversión (sin relevo)

Rama: `feat/si-v21-p7-validation-rollback` (apilada sobre `feat/si-v21-p6-local-learning`).  
Estado: **Validación y reversión preparadas · el relevo NO se ha realizado (`ActiveSelectorMode.LEGACY`)**.

## 1. Controlador de relevo y reversión

- `V21SelectorCutoverController` arranca siempre en **`ActiveSelectorMode.LEGACY`** con `canRetireLegacySelector() == false`.
- `rollbackToLegacy()` desactiva en un solo paso todos los flags V2.1 (`p0..p7`), limpia el observador pasivo P2, revierte P6 a reglas fijas P2 y restaura `LEGACY`.
- `CutoverReadinessGate` bloquea el relevo ante cualquiera de estos casos:
  - Fallo de identidad (`wrongSubstitutions > 0`).
  - Pérdida indebida de voz (`unintendedVoiceLossEpisodes > 0`).
  - Segundos duplicados (`duplicateSeconds > 0`) o atribuidos a precargas (`preloadAttributedSeconds > 0`).
  - Cualquier solicitud o byte propio del observador P2 (`> 0`).
  - Presupuestos P0 sin congelar/medir o excedidos (`p50/p95 > 1,05×B`, `CPU > 1,05×B`, `energía > 1,05×B`, `PSS > B + 10 MiB`, `APK > 1,03×B`, `datos móviles > 1,02×B`).
  - Tasa observada < 90 % o (en ronda confirmatoria) límite inferior de Wilson 95 % ≤ 90 %.
  - Reversión sin ensayar o ausencia de aprobación explícita del propietario.

## 2. Criterio estadístico Wilson 95 % bilateral (`WilsonInterval`)

Verificado en pruebas unitarias con los tres ejemplos exactos del plan V2.1:
- `279 / 300`: `89,54 % – 95,38 %` (inferior ≤ 90 % → bloqueado en ronda confirmatoria).
- `280 / 300`: límite inferior `89,93 %` (≤ 90 % → bloqueado).
- `281 / 300`: límite inferior `90,32 %` (> 90 % → cumple el criterio estadístico).

## 3. Matriz consolidada de las 8 ramas (P0–P7)

| Fase | Rama | Flag (default `false`) | Reversión | Estado |
| --- | --- | --- | --- | --- |
| P0 | `feat/si-v21-p0-voice-loss-baseline` | `p0DiagnosticCapture` | Flag `false` / revertir PR | Pendiente de ensayo vocal 0/20 y presupuestos en teléfono |
| P1 | `feat/si-v21-p1-metadata-identity` | `p1StrictMetadataIdentity` | Flag `false` / revertir PR | Implementado apagado · pendiente revisión |
| P2 | `feat/si-v21-p2-deterministic-selector` | `p2DeterministicSelector`, `p2PassiveObserver` | Flags `false` + `reset()` / revertir PR | Implementado apagado (0 req / 0 bytes) · pendiente revisión |
| P3 | `feat/si-v21-p3-recovery-cache-continuity` | `p3RecoveryPilot` | Flag `false` / revertir PR | Implementado apagado (sin cambios entre plataformas) |
| P4 | `feat/si-v21-p4-providers-compatibility` | N/A (auditoría + lab aislado) | Revertir PR | Auditoría y arneses externos listos · sin cambios Gradle |
| P5 | `feat/si-v21-p5-acoustic-prototype` | `p5AcousticPrototype` | Flag `false` / revertir PR | Prototipo FFT 14 bandas aislado · sin cambios plataforma |
| P6 | `feat/si-v21-p6-local-learning` | `p6LocalLearning` | `revertToFixedRules()` / revertir PR | Solo aprendizaje local apagado · **telemetría excluida** |
| P7 | `feat/si-v21-p7-validation-rollback` | `p7DualSelectorRollbackReady` | `rollbackToLegacy()` / revertir PR | Preparado · **relevo NO ejecutado** |

## 4. Plantilla de sincronización GitHub ↔ Notion (D41)

Completar tras abrir/validar los PR en GitHub:
- Enlace de cada PR (P0–P7) y SHA validado.
- Enlace a la ejecución única de `.github/workflows/android.yml` (5/5 trabajos + dos APK Release `arm64-v8a` y `armeabi-v7a`).
- Acta de P0 con resultado de los 20 intentos vocales y presupuestos `B` congelados.
- Solicitud de aprobación expresa del propietario antes de cualquier activación o relevo.
