# Aurelis Intelligence Beta

- Gestor en pausa
- Etapa actual: complete
- Motivo: FMA small/medium added 1 eligible recording; minimum 12. No training notebook was submitted. The approved 156,770-parameter head remains selected.
- GPU imputada al presupuesto: 6.17 h
- GPU reservada: 0.00 h
- Cuota libre observada antes de la última solicitud: 29.90 h
- Progreso general validado: 50 %
- Progreso de convergencia: no estimable

## Trabajo comprobado

- automation: authenticated, free quota and state persisted, checkpoint recovered in another GPU session, autonomous handoff verified, licensed data and features verified
- integration: independent public identity change verified
- training: independent ranking evaluated, musical context genre evaluated
- validation: FP32 ranking ONNX parity in CPU

Entrenamiento CPU · [v1 de emmanuel503xd/aurelis-intelligence-batch-2d08b96e73cbd84d57fe](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-2d08b96e73cbd84d57fe/output) · ERROR

## Finalización acotada

- Límite UTC: 2026-12-03T21:54:00+00:00
- Estado: optimizer_steps_verified
- Checkpoints intensivos identificados; la carga vuelve a comprobar sus SHA-256.
- CPU FP32, 4 hilos, batch 128, máximo 12 épocas por semilla; paciencia 4.
- ONNX aprobado intacto; no se declara entrenamiento por estado ACCEPTED/RUNNING.
- Evaluación externa y Android: consultar las ejecuciones de Actions; no son aprobaciones nuevas.
- Semilla 2601: 88 pasos verificados, 4 épocas; checkpoint bbd96dbf97e3d51f2731ec6de9a257396b29a24b7b9c7652bd933d9a97238caf
- Semilla 2602: 88 pasos verificados, 4 épocas; checkpoint 19a8415973153f5f95d6bb9fed95dc939ad48c09ca12acdcf893685b8d56faac
- Semilla 2603: 88 pasos verificados, 4 épocas; checkpoint aa9823fa90e55134c65502ffc52c1af1198e65cff7424834cca986cbef3d0e6d

## Campaña de dos horas

- ID: aurelis-beta-20261203T220345Z
- Etapa: finished
- Kaggle: complete
- Pasos verificados: {'2601': 0, '2602': 0, '2603': 0}
- Grabaciones verificadas: 3175
- Decisión: FMA small/medium added 1 eligible recording; minimum 12. No training notebook was submitted. The approved 156,770-parameter head remains selected.
- Referencias: 156770 parámetros aprobados, 161139 en comparación, nDCG@10 de validación 0.50149
- Notebook: [v1 de emmanuel503xd/aurelis-intelligence-prepare-60dd2aa15343adc7daaf](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-prepare-60dd2aa15343adc7daaf/output)
- [android](https://github.com/ed0668822/Aurelis-Music/actions/runs/47275148838) · conclusion=success, Prepare Android SDK and ARM64 APKs=success, Numerical parity of the ARM64 APK through the x86_64 Android emulator=success, Upload ARM64 debug APK and emulator measurements=success, physical_arm64=not_measured
- [android_retest](https://github.com/ed0668822/Aurelis-Music/actions/runs/47216657107) · state=queued
- [external](https://github.com/ed0668822/Aurelis-Music/actions/runs/47214092699) · conclusion=success, sample_sha256=60ff7e5d555b52d3f9520a718b4fa5f08a49519eb4bb3160f53ace26d2166f11, scoring_run=47233250613, state=sealed, verified_recordings={'test': 64, 'validation': 64}

## Integración Android del modelo aprobado

- Respaldo `pre-integracion` en `b67b7cb36e66b1338aa37314d5d1a8c3c59f2406`.
- Código `89cc89caa2704f92e1c4f4334e8d9891af45b28d`. ONNX FP32 con 156770 parámetros. SHA‑256 `5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7`. Pasos del optimizador en esta integración: 0.
- Compilación, pruebas unitarias y paridad ONNX del APK ARM64 en emulador x86_64. [Ejecución y APK](https://github.com/ed0668822/Aurelis-Music/actions/runs/47230197793).
- Cabeza ONNX a 1 hilo, 64 muestras. p50 1.371 ms, p95 3.888 ms y p99 6.041 ms. PSS del proceso antes y después 390122 y 494501 KiB.
- [Validación ONNX](https://github.com/ed0668822/Aurelis-Music/actions/runs/47230197793) · verificada.
- [Compilación, lint y pruebas Android](https://github.com/ed0668822/Aurelis-Music/actions/runs/47230197266) · APK Debug y Release, lint y JVM verificados. Falló la prueba de navegación al buscar Technical details tras volver de Live resources..
- Prueba en ARM64 físico pendiente.

## Estabilización de Aurelis Intelligence Beta

- Muestra externa con 64 artistas de validación y 64 de prueba. [Inventario sellado](https://github.com/ed0668822/Aurelis-Music/actions/runs/47214092699).
- FMA Large tiene 1695 grabaciones candidatas de 262 artistas. Son registros de catálogo. La validación acústica queda pendiente. [Inventario](https://github.com/ed0668822/Aurelis-Music/actions/runs/47234682261).
- Prueba local en x86_64, APK ARM64. 0 underruns y 0 rebufferings durante 16774 ms de progreso. [Resultados](https://github.com/ed0668822/Aurelis-Music/actions/runs/47234213245).
- [Android y ONNX](https://github.com/ed0668822/Aurelis-Music/actions/runs/47235793798) · en cola.
- [Evaluación externa](https://github.com/ed0668822/Aurelis-Music/actions/runs/47233250613) · en ejecución.
- Diagnóstico en Android ARM64 físico pendiente.
- Entrenamiento iniciado: no. GPU utilizada en esta estabilización: 0 s.

## Salidas comprobadas

- recover · [v1 de emmanuel503xd/aurelis-intelligence-recover-ab4dbe516f104a12082b](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-recover-ab4dbe516f104a12082b/output) · grabaciones 127 · época 4 · parámetros 105525 · nDCG@10 0.49045079236808425 · referencia 0.491627984167277 · checkpoint 04b0800b98b00112513ccb04a1c20199928e9ff61996f8035bbf55ed9cd09fbf
- prepare · [v1 de emmanuel503xd/aurelis-intelligence-prepare-7056b7e3ea6606074863](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-prepare-7056b7e3ea6606074863/output) · grabaciones 1000 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- trial · [v1 de emmanuel503xd/aurelis-intelligence-trial-0df2a5d036da36af9169](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-trial-0df2a5d036da36af9169/output) · grabaciones 1000 · época 24 · parámetros 111330 · nDCG@10 0.44494440906965815 · referencia 0.4485227913146227 · checkpoint 33abe44cad9448fbde15eb87035fd46a550dbebabaeb8f3277ede2fbd2feafae
- trial · [v1 de emmanuel503xd/aurelis-intelligence-trial-d13a657d6b63053216bb](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-trial-d13a657d6b63053216bb/output) · grabaciones 1000 · época 26 · parámetros 111330 · nDCG@10 0.44494440906965815 · referencia 0.4485227913146227 · checkpoint b04d43ecf15904e34f486da106213b39a538701a50a60bf753f7f2f6f0372744
- trial · [v1 de emmanuel503xd/aurelis-intelligence-trial-be944b1f52cef2e5e050](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-trial-be944b1f52cef2e5e050/output) · grabaciones 1000 · época 24 · parámetros 111330 · nDCG@10 0.4585480461419052 · referencia 0.4485227913146227 · checkpoint 88e1681eaba634b33d9a1b12a62a964080c459b8232fe95a53a9237f3f5d47f8
- trial · [v1 de emmanuel503xd/aurelis-intelligence-trial-ddac6d193a83fdec45de](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-trial-ddac6d193a83fdec45de/output) · grabaciones 1000 · época 25 · parámetros 111330 · nDCG@10 0.4585480461419052 · referencia 0.4485227913146227 · checkpoint 6d08cd42bec59b8d192088e7a85f761d569e57ea7394e31689a0a2c331992e03
- batch · [v1 de emmanuel503xd/aurelis-intelligence-batch-223147acd395a608bde5](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-223147acd395a608bde5/output) · grabaciones 1000 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-223147acd395a608bde5](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-223147acd395a608bde5/output) · grabaciones 1000 · época 15 · parámetros 156770 · nDCG@10 0.45389634268462337 · referencia 0.4485227913146227 · checkpoint 43f929bb191f28987f25134e79ccd18c53438cf10a3e21ec993d53df9f0d25cf
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-223147acd395a608bde5](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-223147acd395a608bde5/output) · grabaciones 1000 · época 23 · parámetros 156770 · nDCG@10 0.4544213777793903 · referencia 0.4485227913146227 · checkpoint 5cc393634df4dc26b76ef9972785ed254ddca1a5282756a9873a72ddfbc5ef24
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-223147acd395a608bde5](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-223147acd395a608bde5/output) · grabaciones 1000 · época 14 · parámetros 156770 · nDCG@10 0.45196818457765353 · referencia 0.4485227913146227 · checkpoint a140790a5d94596ec00d44c61d4d7dd712649bded7c19fa42deba4d5184a80f9
- batch · [v1 de emmanuel503xd/aurelis-intelligence-batch-e67d78f19f23a13a155e](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-e67d78f19f23a13a155e/output) · grabaciones 1000 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-e67d78f19f23a13a155e](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-e67d78f19f23a13a155e/output) · grabaciones 1000 · época 36 · parámetros 156770 · nDCG@10 0.4717468854924279 · referencia 0.4485227913146227 · checkpoint da3353f5b0bbec2ce8a1e9894f8a875ac93a13579c69f9d1d2131bd3d0fca298
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-e67d78f19f23a13a155e](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-e67d78f19f23a13a155e/output) · grabaciones 1000 · época 39 · parámetros 156770 · nDCG@10 0.470335766426656 · referencia 0.4485227913146227 · checkpoint 9ec6132748a209911a31fecc19e7696dedff6a20b21d67c81f4cfdf5077fd7a6
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-e67d78f19f23a13a155e](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-e67d78f19f23a13a155e/output) · grabaciones 1000 · época 36 · parámetros 156770 · nDCG@10 0.4713580261139916 · referencia 0.4485227913146227 · checkpoint f9679d21155590b6058d31c9807a6f5c85154dfed9a23a488e8664f0fbd95d25
- batch · [v1 de emmanuel503xd/aurelis-intelligence-batch-c31e209ec85bf252b44b](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-c31e209ec85bf252b44b/output) · grabaciones 1000 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-c31e209ec85bf252b44b](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-c31e209ec85bf252b44b/output) · grabaciones 1000 · época 35 · parámetros 156770 · nDCG@10 0.4992105387048976 · referencia 0.4485227913146227 · checkpoint 008761ddb7e2df30d57f169c0020b62ea23f806c83e825a5d79ae48f3cc00bbb
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-c31e209ec85bf252b44b](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-c31e209ec85bf252b44b/output) · grabaciones 1000 · época 38 · parámetros 156770 · nDCG@10 0.49330929086929165 · referencia 0.4485227913146227 · checkpoint 681160a7bec35968474b5804fcb6ceadb27ecea5e6cbe711b456facfcd516e31
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-c31e209ec85bf252b44b](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-c31e209ec85bf252b44b/output) · grabaciones 1000 · época 35 · parámetros 156770 · nDCG@10 0.4997795657645079 · referencia 0.4485227913146227 · checkpoint 3d8468a2706bd0ef117030504d9995683fc59e416053f6554c781ac6b819f772
- batch · [v1 de emmanuel503xd/aurelis-intelligence-batch-3411a02d84e84c55c05d](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-3411a02d84e84c55c05d/output) · grabaciones 1000 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-3411a02d84e84c55c05d](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-3411a02d84e84c55c05d/output) · grabaciones 1000 · época 28 · parámetros 288098 · nDCG@10 0.49590563156984047 · referencia 0.4485227913146227 · checkpoint b7651e097b2ee7c9571cb45afefa2b4396df90febba85aa6ee1cb928d099cf93
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-3411a02d84e84c55c05d](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-3411a02d84e84c55c05d/output) · grabaciones 1000 · época 28 · parámetros 288098 · nDCG@10 0.49523473242620164 · referencia 0.4485227913146227 · checkpoint 62941dd8d150a95fbd14f3b5ec1ec3b4d1e0e2b8914cadf4723fa764763f3f06
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-3411a02d84e84c55c05d](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-3411a02d84e84c55c05d/output) · grabaciones 1000 · época 36 · parámetros 288098 · nDCG@10 0.49541319710059306 · referencia 0.4485227913146227 · checkpoint bee9816b887d9dbf864c60e4657bbb9456b9e3183127bf513b7fcea3133048e7
- final · [v1 de emmanuel503xd/aurelis-intelligence-final-368404ad3d85eaf58a81](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-final-368404ad3d85eaf58a81/output) · grabaciones 1000 · época — · parámetros 156770 · nDCG@10 0.37738735197812195 · referencia 0.3298589573742196 · checkpoint —
- trial · [v1 de emmanuel503xd/aurelis-intelligence-trial-7efd3406121fb03291e5](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-trial-7efd3406121fb03291e5/output) · grabaciones 1000 · época 19 · parámetros 111330 · nDCG@10 0.4589691338316418 · referencia 0.4485227913146227 · checkpoint fede880d1f240d732b62e1fef3ca0886a5dd998e05666a40e4c786cc52ccfcf1
- prepare · [v1 de emmanuel503xd/aurelis-intelligence-prepare-445458a002086636e241](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-prepare-445458a002086636e241/output) · grabaciones 3174 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- contexto · [v1 de emmanuel503xd/aurelis-intelligence-context-278731f2c563543a4a5c](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-context-278731f2c563543a4a5c/output) · grabaciones 1000 · parámetros 40894 · mAP de validación 0.2656094470231035 · sin aprobación · 9.259872294000019 s
- contexto · [v1 de emmanuel503xd/aurelis-intelligence-context-33e1859c7925721d49db](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-context-33e1859c7925721d49db/output) · grabaciones 3174 · parámetros 43861 · mAP de validación 0.4794607888044723 · sin aprobación · 19.082300105999934 s
- batch · [v1 de emmanuel503xd/aurelis-intelligence-batch-9aaa9d48408ef2676b04](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-9aaa9d48408ef2676b04/output) · grabaciones 3174 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-9aaa9d48408ef2676b04](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-9aaa9d48408ef2676b04/output) · grabaciones 3174 · época 13 · parámetros 489459 · nDCG@10 0.47778374356411285 · referencia 0.4617139759865453 · checkpoint 3932d9dcbcb3fb2c46adcd55ce4cf607cc5b620777943f46b400de2cf6f56e07
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-9aaa9d48408ef2676b04](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-9aaa9d48408ef2676b04/output) · grabaciones 3174 · época 13 · parámetros 489459 · nDCG@10 0.4911178562377081 · referencia 0.4617139759865453 · checkpoint ce94c0d81777aef34853d885e05b5db5ce5ba9f01962164eba23aabc5fc462d3
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-9aaa9d48408ef2676b04](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-9aaa9d48408ef2676b04/output) · grabaciones 3174 · época 13 · parámetros 489459 · nDCG@10 0.47887688914268633 · referencia 0.4617139759865453 · checkpoint 634c3b3c8fb96f31576eea65f6e2538c60bc9d08552d0b5ddee016f7a56a3956
- probe · [v1 de emmanuel503xd/aurelis-intelligence-probe-1daba72015635a64df04](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-probe-1daba72015635a64df04/output) · grabaciones — · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- probe · [v1 de emmanuel503xd/aurelis-intelligence-probe-e8801239d1d8730373fe](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-probe-e8801239d1d8730373fe/output) · grabaciones — · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- batch · [v1 de emmanuel503xd/aurelis-intelligence-batch-e7093c13817e68a01dd3](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-e7093c13817e68a01dd3/output) · grabaciones 3174 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-e7093c13817e68a01dd3](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-e7093c13817e68a01dd3/output) · grabaciones 3174 · época 13 · parámetros 161139 · nDCG@10 0.48152447025544703 · referencia 0.4617139759865453 · checkpoint 2ff3804063752572f1e768516f38c3874dba05b781b7933f0eb1190fa47da915
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-e7093c13817e68a01dd3](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-e7093c13817e68a01dd3/output) · grabaciones 3174 · época 13 · parámetros 161139 · nDCG@10 0.4901757065898198 · referencia 0.4617139759865453 · checkpoint 2b91cbab789ff447a90b09c26610f84d3c5df073e8e7eaf1271129445564f76b
- trial · [v1 de emmanuel503xd/aurelis-intelligence-batch-e7093c13817e68a01dd3](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-batch-e7093c13817e68a01dd3/output) · grabaciones 3174 · época 13 · parámetros 161139 · nDCG@10 0.47972278974714944 · referencia 0.4617139759865453 · checkpoint 05e89c0eee08742730d267960f421b38a79c9ffe65724e6472eac1d50580aca6
- refine · [v1 de emmanuel503xd/aurelis-intelligence-refine-21fb8f58fcea454511a7](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-refine-21fb8f58fcea454511a7/output) · grabaciones 3174 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- refine · [v1 de emmanuel503xd/aurelis-intelligence-refine-beb57240ceb6d82c932c](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-refine-beb57240ceb6d82c932c/output) · grabaciones 3174 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- refine · [v1 de emmanuel503xd/aurelis-intelligence-refine-06a6294998d3cb60e69a](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-refine-06a6294998d3cb60e69a/output) · grabaciones 3174 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- refine · [v1 de emmanuel503xd/aurelis-intelligence-refine-994cb130849117b8c2b6](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-refine-994cb130849117b8c2b6/output) · grabaciones 3174 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —
- prepare · [v1 de emmanuel503xd/aurelis-intelligence-prepare-60dd2aa15343adc7daaf](https://www.kaggle.com/code/emmanuel503xd/aurelis-intelligence-prepare-60dd2aa15343adc7daaf/output) · grabaciones 3175 · época — · parámetros — · nDCG@10 — · referencia — · checkpoint —

[Recuperación automática verificada](https://github.com/ed0668822/Aurelis-Music/actions/runs/47040161874)

[Envío automático de la siguiente etapa](https://github.com/ed0668822/Aurelis-Music/actions/runs/47040163405)

[Última ejecución de control](https://github.com/ed0668822/Aurelis-Music/actions/runs/47215371790)
