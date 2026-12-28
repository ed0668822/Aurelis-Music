# P6 · Aprendizaje local opcional (telemetría excluida)

Rama: `feat/si-v21-p6-local-learning` (apilada sobre `feat/si-v21-p5-acoustic-prototype`).  
Estado: **Solo aprendizaje local, apagado por defecto (`p6LocalLearning = false`) · telemetría remota excluida por completo**.

## 1. Exclusión expresa de telemetría

Por instrucción directa del propietario:
- **No existen endpoints de telemetría.**
- **No existen envíos de red ni contadores remotos.**
- **No se registran identificadores persistentes, títulos, consultas, URLs, huellas ni eventos por canción.**
- `P7` puede avanzar sin telemetría remota ni aprendizaje activado.

## 2. Aprendizaje local acotado (`LocalRouteLearner`)

- Almacena únicamente contadores en memoria acotada (`maxKeys = 128`) por par `(routeId, network)`: intentos, éxitos y latencia acumulada.
- **Invariante de seguridad:** solo puede **permutar** las rutas ya permitidas por `DeterministicRouteSelector` (P2). Nunca añade, activa ni sustituye rutas fuera de ese conjunto (excluye `jiosaavn` y rutas entre plataformas sin verificar).
- **Vuelta automática a reglas fijas P2** cuando:
  - El flag `p6LocalLearning` está en `false` (por defecto).
  - No existe historial suficiente (`minSamplesPerArm`, 5 por defecto).
  - Se activa la guarda de regresión (`regressionGuardTripped = true`).

## 3. Evaluación en muestra reservada (`HoldoutLearningEvaluator`)

- Compara `LocalRouteLearner` frente a las reglas fijas de P2 sobre una muestra reservada.
- Emite `BENEFIT_MEASURED` únicamente cuando mejora tasa de éxito (o iguala éxito reduciendo latencia).
- Emite `FALLBACK_TO_P2` y activa `regressionGuardTripped = true` si detecta regresión.

## 4. Reversión

Mantener `p6LocalLearning = false` (por defecto), llamar a `V21LocalLearningBridge.revertToFixedRules()` o revertir este PR.

## 5. Pendiente

- Evaluar con datos reales en muestra reservada antes de considerar activar el flag en dispositivo.
