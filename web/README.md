# web/ — Panel administrativo (Django)

Responsable: **Fabian Quispe** (Web)

Python 3.14 · Django 6.1 · PostgreSQL

Pantallas del **administrador** y del **cajero**. Es un cliente de la API de `api/`:
las reglas del negocio viven allá, aquí solo se muestran y se capturan datos.

## Levantarlo

Primero la base de datos, que vive en `datos/`:

```bash
cd ../datos && docker compose up -d
```

Después el panel:

```bash
cd web
python3 -m venv .venv && source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r requirements.txt
python manage.py runserver                            # http://localhost:8000
```

No hace falta `.env` para trabajar en local: los valores por defecto ya apuntan al
contenedor de `datos/`. Para cambiarlos, copia `.env.example` como `.env`.

## Comprobar que está vivo

| Ruta | Qué devuelve |
|---|---|
| `GET /` | Pantalla de arranque: tablas del modelo, roles y turnos leídos de la base |
| `GET /salud/` | JSON con el estado, las tablas visibles y la URL de la API |
| `GET /admin/` | Admin de Django (requiere superusuario) |

```bash
curl -s localhost:8000/salud/
```

## El modelo de datos no se define aquí

Las tablas las crea `datos/migraciones/` (GRIFO-12), que es la fuente única. Los modelos
de `tablero/models.py` las leen con **`managed = False`**: Django no las crea, no las
altera y no genera migraciones para ellas. Si hace falta un cambio de modelo, es una
migración nueva en `datos/`, revisada por Anders.

Por eso las pruebas usan un runner propio (`panel/runner_pruebas.py`) que trabaja contra
la base compartida en vez de crear una vacía.

## Estructura

```
panel/        configuración del proyecto (settings, urls, runner de pruebas)
tablero/      app principal: modelos compartidos, vistas y pruebas
plantillas/   plantillas HTML
```

## Pruebas

```bash
python manage.py test
```

Cinco pruebas: que los 3 roles y los 3 turnos del negocio existan, que los modelos sean
no gestionados, y que `/` y `/salud/` respondan con las 28 tablas. Necesitan la base
levantada; en CI, GitHub Actions arranca un PostgreSQL 17 y le aplica la migración.

## Lo que viene

Las pantallas reales llegan en sus propias historias: acceso (GRIFO-20), mantenimiento de
tanques y productos (GRIFO-28), islas (GRIFO-34), punto de venta (GRIFO-46), cierre de
turno (GRIFO-52), clientes (GRIFO-60), indicadores (GRIFO-65) y exportaciones (GRIFO-66).
