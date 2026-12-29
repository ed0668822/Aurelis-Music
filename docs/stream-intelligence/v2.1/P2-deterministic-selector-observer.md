# P2 · Selector determinista y observación pasiva (0 solicitudes propias)

Rama: `feat/si-v21-p2-deterministic-selector` (apilada sobre `feat/si-v21-p1-metadata-identity`).  
Estado: **Implementado detrás de flags apagados por defecto (`p2DeterministicSelector = false`, `p2PassiveObserver = false`) · pendiente de revisión y mediciones en teléfono**.

## 1. Contrato de 0 solicitudes y 0 bytes propios

- `DeterministicRouteSelector` (`:stream-intelligence`): selector puro de reglas fijas (D03, D23, D24, D44) sobre una copia inmutable `DecisionInputSnapshot` con únicamente datos disponibles **al momento de decidir**.
- `PassiveDecisionObserver` (`:stream-intelligence`): observador en memoria acotada (256 entradas por defecto, D34, D47) sin dependencias de red, proveedores, colas, caché, prioridades, estadísticas ni salud.
  - Emite **exactamente `0` solicitudes** y **`0` bytes de red propios**.
  - Registra coincidencias, desacuerdos, datos faltantes y tiempo local de evaluación (`evaluationNanos`).
  - Cuando la ruta recomendada no fue ejecutada por el selector actual, su resultado se marca explícitamente como **`ExecutionVerdict.UNKNOWN`** (nunca se infiere éxito).
- `V21PassiveObserverBridge` (`:app`): retorna inmediatamente cuando `p2PassiveObserver == false` (por defecto). Aun encendido en pruebas, el selector actual conserva el control total.

## 2. Prevención de fuga de información futura

- `observeDecision(snapshot)` congela una copia defensiva del estado en el instante `t` y calcula la recomendación determinista antes de conocer el resultado.
- `recordOutcome(outcome)` se llama después con el resultado real ya ocurrido únicamente para comparar y evaluar la decisión.

## 3. Reglas aplicadas en el selector determinista

- Excluye proveedores retirados (`jiosaavn`), rutas bloqueadas, rechazadas manualmente, no saludables o rutas entre plataformas sin verificación vigente / sin verificador validado.
- Equilibra estabilidad histórica conocida (`0.45`), calidad efectiva por clase de códec más allá del bitrate bruto (`0.30`, D23) y velocidad esperada (`0.25`), respetando techos de bitrate y penalizando lossless no solicitado bajo batería/memoria bajas o red medida/lenta.

## 4. Pruebas ejecutadas (verificación local)

- `DeterministicSelectorAndObserverTest`:
  - Verifica con contadores espía **exactamente 0 solicitudes y 0 bytes adicionales** con observador encendido vs apagado.
  - Verifica inmutabilidad de las entradas y exclusión de `jiosaavn` y rutas no verificadas.
  - Verifica `ExecutionVerdict.UNKNOWN` para rutas no ejecutadas, conteo de coincidencias, desacuerdos y datos faltantes.
  - Verifica que el resultado futuro no afecta el orden emitido en `observeDecision(...)`.
  - Verifica acotación de memoria (`maxEntries`) y sobrecarga local acotada.
- `P2PassiveObserverBridgeTest`:
  - Verifica flags apagados por defecto y 0 solicitudes / 0 bytes / 0 efectos colaterales.

## 5. Reversión

Mantener `p2DeterministicSelector = false` y `p2PassiveObserver = false` (por defecto), llamar a `V21PassiveObserverBridge.reset()` o revertir este PR.

## 6. Pendiente

- Medir sobrecarga real en el teléfono del propietario y contrastar contra los presupuestos P0 una vez congelados (sin mediciones inventadas).
