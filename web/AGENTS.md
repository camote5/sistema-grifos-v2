# AGENTS.md — web/ (Django)

Reglas comunes en [`../AGENTS.md`](../AGENTS.md). Detalle en la sección 6 de
[`../docs/estandar-codigo.md`](../docs/estandar-codigo.md).

**Dueño:** Fabian Quispe · Python 3.14 · Django 6.1

## El panel es un cliente de la API

- Las operaciones del negocio (registrar, cobrar, cerrar turno) se hacen **llamando a la API**,
  nunca escribiendo en la base desde Django.
- Leer la base directamente solo para catálogos y reportes, con modelos **`managed = False`**.
- No generes migraciones de Django para tablas del negocio: el modelo es de `../datos/`.

## Estructura y reglas

- Una app por módulo del negocio (`inventario`, `caja`, `reportes`); `tablero` tiene inicio,
  salud y los modelos compartidos.
- Llamadas a la API en `cliente_api.py` de cada app, **siempre con timeout**.
- Plantillas en `plantillas/<app>/`; URLs con espacio de nombres: `{% url 'caja:cerrar_turno' %}`.
- PEP 8, anotaciones de tipo en funciones nuevas, `Decimal` para dinero.
- Configuración por variables de entorno; `.env.example` como referencia. Nunca desactives CSRF.

## Probar

Las pruebas usan un runner propio (`panel/runner_pruebas.py`) que trabaja contra la base
compartida: no crea una base vacía, porque no tendría las tablas del negocio.

```bash
cd ../datos && docker compose up -d
cd ../web && source .venv/bin/activate
python manage.py check && python manage.py test
python manage.py runserver && curl -s localhost:8000/salud/
```
