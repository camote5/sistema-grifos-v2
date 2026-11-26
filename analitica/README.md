# analitica/ — API de analítica (Django + DRF, v2)

Toda la analítica de lo que ya pasó: reportes, tendencias y exportaciones. **Solo lee.** La lógica del
negocio y todo lo que escribe es de Spring (`api/`). Diseño: `docs/v2/backend.md` 4.16.

## Cómo se protege

- **No puede escribir:** se conecta con un usuario que hereda el rol `grifo_analitica` (migración V24),
  que solo tiene `SELECT` sobre el esquema `analitica`. Además, cada transacción nace de solo lectura y
  una consulta que pase de 15 s se corta.
- **No ve datos sensibles:** el esquema `analitica` son vistas con solo las columnas que usan los
  reportes: sin hashes, credenciales, secretos, XML ni DNI.
- **No fabrica tokens:** verifica los de Spring (RS256) con su llave pública (`/api/v1/auth/jwks`), y
  exige que el usuario siga activo.
- **Sin valores por defecto:** sin una variable de entorno, no arranca. `DEBUG` viene apagado.

## Rutas

| Ruta | Quién | Qué |
| --- | --- | --- |
| `GET /analitica/salud` | Público | Estado del servicio y de su base |
| `GET /analitica/v1/reportes/diario?fecha=2026-10-20&estacionId=1` | ADMIN, DUENO, REPORTES | Reporte del día |
| `GET /analitica/v1/reportes/semanal?semana=2026-W43` | ADMIN, DUENO, REPORTES | Semana ISO |
| `GET /analitica/v1/reportes/mensual?mes=2026-10` | ADMIN, DUENO, REPORTES | Mes |

Los reportes dan los mismos números que `GET /api/v1/reportes/*` de Spring, sin la sección `inventario`
(stock y merma son cálculos del negocio y siguen en Spring).

`GET /analitica/v1/estaciones` lista las estaciones (`id`, `codigo`, `nombre`, `activo`) de las que se puede pedir un
reporte con `estacionId`.

## En el centro

La misma aplicación sirve al dueño los reportes de **todas las sedes** (docs/v2/backend.md 4.22): se despliega contra
la base `grifo_central`, cuyo esquema `analitica` tiene las mismas vistas sobre el modelo consolidado, con
`GRIFO_JWKS_URL` apuntando a la JWKS de `ms-central` y `GRIFO_JWT_EMISOR=grifo-central`. Ahí solo entra el rol
`DUENO`, `estacionId` es el id de la sede y, sin él, el reporte suma todas.

## Levantarlo

```bash
cd datos && docker compose up -d                 # base en localhost:5433 (con V24 aplicada por la API)
cd analitica
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
cp .env.example .env                             # completar; luego exportarlas en la terminal
.venv/bin/python manage.py runserver 8090
```

## Pruebas

Crean su propia base temporal vacía, le aplican `datos/migraciones` y la borran al terminar; nunca
tocan la base de desarrollo.

```bash
.venv/bin/python manage.py test --settings=analitica.settings_pruebas
```
