# AGENTS.md — datos/ (PostgreSQL)

Reglas comunes en [`../AGENTS.md`](../AGENTS.md). Detalle en la sección 8 de
[`../docs/estandar-codigo.md`](../docs/estandar-codigo.md).

**Dueño:** Anders Diaz · PostgreSQL 17 · migraciones con formato Flyway

Esta carpeta es la **fuente única del modelo** para las tres aplicaciones. Cualquier cambio aquí
afecta a `api/`, `web/` y `movil/` a la vez.

## Reglas

- Una migración por cambio: `migraciones/V<n>__<descripcion>.sql`, con `n` consecutivo.
- **Nunca edites una migración que ya esté en `develop`**: se corrige con una nueva.
- Tablas en `snake_case` y singular; PK `id`; FK `<tabla>_id`.
- `timestamptz` para fechas, `numeric(12,2)` para dinero, `numeric(12,3)` para galones.
- Estados con `varchar` + `CHECK`, no `ENUM`. `not null` explícito en los obligatorios.
- Actualiza `modelo-er.md` en el mismo PR.

## Probar sobre una base vacía

```bash
docker compose down -v && docker compose up -d
docker compose ps                       # esperar a que diga (healthy)
psql -h localhost -U grifo -d grifo -c "\dt"
```
