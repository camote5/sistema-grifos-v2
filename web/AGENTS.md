# AGENTS.md — web/ (Django)

Reglas comunes en [`../AGENTS.md`](../AGENTS.md). Detalle en la sección 6 de
[`../docs/estandar-codigo.md`](../docs/estandar-codigo.md). Diseño de la v2 en
[`../docs/v2/backend.md`](../docs/v2/backend.md).

**Dueño:** Fabian Quispe · Python 3.14 · Django 6.1

## El panel es un cliente de la API (v2)

- **No hay base de datos** (`DATABASES = {}`): ni modelos, ni `django.contrib.auth`, ni admin.
  Todo se lee y se escribe **llamando a la API**.
- La sesión (token, nombre, rol, terminal) va en una cookie firmada; la credencial de la terminal,
  en otra cookie firmada y HttpOnly (`acceso/terminal_local.py`). El navegador nunca ve el token.
- Los montos llegan como `Decimal` (`parse_float=Decimal`) y se envían como texto.

## Estructura y reglas

- Apps: `acceso` (sesión y terminal), `playa` (terminal de ventas), `tablero` (resumen, cajas,
  comprobantes, reportes), `inventario`, `personal`, `configuracion`.
- Llamadas a la API en `cliente_api.py` de cada app, **siempre con timeout** (la función común es
  `acceso.cliente_api.llamar`).
- Plantillas en `plantillas/<app>/`; estilos en `estaticos/grifo.css` y JavaScript sin
  dependencias en `estaticos/js/`. Todo el texto en español.
- PEP 8, anotaciones de tipo en funciones nuevas, `Decimal` para dinero.
- Configuración por variables de entorno; `.env.example` como referencia. Nunca desactives CSRF.

## Probar

Las pruebas no necesitan la API ni una base: usan `SimpleTestCase` y simulan la API con
`acceso/simulacion.py`.

```bash
cd web && source .venv/bin/activate
python manage.py check && python manage.py test
python manage.py runserver 8001 && curl -s localhost:8001/salud/
```
