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
| `GET /` | Inicio del panel (pide sesión): tablas del modelo, roles y turnos leídos de la base |
| `GET /salud/` | JSON con el estado, las tablas visibles y la URL de la API (público) |
| `GET /acceso/` · `POST /acceso/` | Inicio de sesión contra la API (GRIFO-20) |
| `POST /acceso/salir/` | Cierre de sesión |

```bash
curl -s localhost:8000/salud/
```

## Inicio de sesión (GRIFO-20)

El panel no valida contraseñas: llama a `POST /api/v1/auth/login` y guarda en la sesión el
token, el usuario y el rol. Solo entran **ADMIN** y **CAJERO**; al playero se le indica que use
la app móvil. La sesión vence junto con el token (8 horas).

- `acceso/cliente_api.py` tiene `llamar()`, que usan todas las apps: pone el token y un timeout
  de 5 s, y convierte los errores RFC 9457 en `ErrorApi` y la API caída en `ApiNoDisponible`.
- `@requiere_sesion` protege una vista: sin sesión redirige a `/acceso/?siguiente=…`; si la API
  responde 401 (token vencido) cierra la sesión; si la API no responde, muestra un aviso en vez
  de un error 500. Las páginas protegidas salen con `Cache-Control: no-store`, así el botón Atrás
  no muestra datos tras cerrar sesión.
- `@requiere_rol("ADMIN")` además restringe por rol (403 con una página propia).
- La sesión va en una **cookie firmada** (`signed_cookies`), porque la base es de `datos/` y no
  tiene la tabla `django_session`. El admin de Django (`/admin/`) no se usa por lo mismo.

Usuario local: `admin` / `admin12345` (lo crea la API al arrancar).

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
tablero/      inicio, salud y modelos compartidos
acceso/       inicio y cierre de sesión, cliente de la API y decoradores (GRIFO-20)
plantillas/   base.html con el menú, y una carpeta por app
estaticos/    panel.css
```

## Pruebas

```bash
python manage.py test
```

- `tablero`: los 3 roles y los 3 turnos del negocio existen, los modelos no son gestionados, y
  `/` y `/salud/` responden con las 28 tablas. Necesitan la base levantada; en CI, GitHub
  Actions arranca un PostgreSQL 17 y le aplica la migración.
- `acceso`: login correcto e incorrecto, playero rechazado, API caída, páginas protegidas,
  `no-store`, redirección segura y cierre de sesión. **Simulan la API** con `unittest.mock`
  (`acceso/simulacion.py`), así que no necesitan la API corriendo.

## Lo que viene

Las pantallas reales llegan en sus propias historias: acceso (GRIFO-20), mantenimiento de
tanques y productos (GRIFO-28), islas (GRIFO-34), punto de venta (GRIFO-46), cierre de
turno (GRIFO-52), clientes (GRIFO-60), indicadores (GRIFO-65) y exportaciones (GRIFO-66).
