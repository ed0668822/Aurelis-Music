# P3 · Recuperación, caché separada y continuidad

Rama: `feat/si-v21-p3-recovery-cache-continuity` (apilada sobre `feat/si-v21-p2-deterministic-selector`).  
Estado: **Implementado detrás de flag apagado por defecto (`p3RecoveryPilot = false`) · cero cambios nuevos entre plataformas sin verificador P5 validado**.

## 1. Componentes y decisiones cubiertas (D04–D10, D14–D16, D18, D25, D26)

| Parámetro | Valores ajustables | Propósito |
| --- | --- | --- |
| Esperas adaptativas (D05) | `800 ms` (Wi-Fi), `1.200 ms` (móvil), `2.000 ms` (lenta/restringida) | Iniciar respaldo elegible sin rebajar identidad y cancelar solicitudes sobrantes |
| Caducidades de equivalencias verificadas (D16) | `7`, `30`, `90` días | Expirar, invalidar ante cambio de edición/revocación/rechazo manual y descartar cachés antiguas sin evidencia |
| Suspensiones progresivas (D25) | `5`, `30`, `120` minutos | Suspender rutas con fallos técnicos repetidos separando extractor, servicio, red y operación (D26) |

## 2. Límite estricto entre plataformas

- `V21RecoveryPilotBridge.isCrossPlatformSwitchEnabled()` está fijado en **`false`** hasta validar y autorizar el verificador acústico de P5.
- Si falla InnerTubeX, el respaldo por NewPipe **del mismo ID de YouTube** sigue disponible. Un fallo de un extractor no declara caída global del servicio.
- Si ambas rutas fallan y no existe equivalencia verificada vigente, se conserva la posición y se registra `NO_VERIFIED_ALTERNATIVE` separado de errores técnicos.
- La rama entre plataformas solo se ejercita en pruebas unitarias con datos simulados.

## 3. Continuidad y conteo de escucha (D06, D07, D08)

- `ContinuityAndListeningGuard` fusiona intervalos solapados (**0 segundos duplicados**) y descarta precargas (**0 segundos atribuidos a precargas** en Replay/ranking).
- Conserva posición, volumen, referencia de letras y estado de AutoMix al reanudar a media pista o ante expiración/cambio de cola.

## 4. Separación de caché (D10, D14)

- `SeparatedVerificationCache` mantiene URLs temporales, equivalencias verificadas y rechazos manuales totalmente separados de `ListeningStats` y Replay.

## 5. Reversión y pendiente

- Mantener `p3RecoveryPilot = false` (por defecto) o revertir el PR.
- Pendiente: ensayar `800/1200/2000 ms`, `7/30/90 d` y `5/30/120 min` en teléfono real y validar tráfico añadido y recuperación tras congelar presupuestos P0.
