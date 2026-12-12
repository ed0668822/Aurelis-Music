# Contribuir a Aurelis Music

Consulta primero [docs/architecture.md](docs/architecture.md) para ubicar cada dominio.

## Flujo
1. Crea una rama desde `main` (`feat/...`, `fix/...`, `chore/...`).
2. Haz cambios pequeños y enfocados; usa `git mv` al mover archivos para conservar el historial.
3. Verifica lo que tocaste:
   - Android: `./gradlew assembleDebug`
   - Web: `cd web && bun install && npm run build`
   - Salas: `npm ci --prefix render/listening-rooms && npm test --prefix render/listening-rooms` (desde `ed0668822/Aurelis-Platform`)
   - Presencia: `cd cloudflare/presence && npm ci && npm test` (desde `ed0668822/Aurelis-Platform`)
   - ML unificado: `PYTHONPATH=ml/unified-intelligence python3 -m unittest discover -s ml/unified-intelligence -p "test_*.py"`
   - Traducciones: `python3 tools/verify_b20_locales.py && python3 tools/verify_studio_locales.py`
4. Abre un Pull Request; CODEOWNERS asigna revisores automáticamente.

## Convenciones
- Commits tipo Conventional Commits (`feat`, `fix`, `chore`, `docs`).
- No subas secretos, keystores ni modelos con licencia no revisada.
