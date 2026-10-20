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
| `GET /inventario/islas/` | Árbol isla → surtidores → mangueras con su producto (GRIFO-34) |
| `GET /inventario/productos/?tipo=` · `…/productos/<id>/` | Productos con precio vigente; detalle con historial (GRIFO-28) |
| `GET /inventario/tanques/` · `…/tanques/nuevo/` · `…/tanques/<id>/` | Tanques: listado, alta y edición de niveles (GRIFO-28) |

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

## Islas y surtidores (GRIFO-34)

`/inventario/islas/` muestra la estructura física del grifo leída de `GET /api/v1/islas`. El
**ADMIN** registra islas, les agrega surtidores y mangueras (número de 1 a 8 y tanque), y las
activa o desactiva; el **CAJERO** ve el árbol en solo lectura. Todo cambio va a la API: si la
API rechaza un dato (código repetido 409, validación 400, regla 422), el error aparece en el
campo o en el formulario que lo causó.

El tanque de una manguera se elige de la tabla `tanque`, leída con un modelo `managed = False`
(`inventario/models.py`): leer catálogos está permitido; crear o editar, no.

## Productos y tanques (GRIFO-28)

- **Productos:** listado con precio vigente y filtro por tipo, alta (con precio inicial
  opcional), edición del nombre y del estado, cambio de precio e historial. El código, el tipo y
  la unidad no se editan.
- **Tanques:** listado con capacidad y niveles, alta (solo con combustibles activos) y edición de
  los niveles de alerta y del estado. La capacidad y el combustible no se editan. La regla
  crítico < mínimo < capacidad la valida la API y su mensaje aparece en pantalla.
- **Decimales exactos:** `llamar()` lee los números de la API como `Decimal`
  (`parse_float=Decimal`) y el panel los envía como texto (`"16.50"`), así nunca pasan por
  `float`. Se muestran con formato peruano (`panel/formatos/es_PE`: S/ 16.50, 10,000 gal).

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
inventario/   islas (GRIFO-34); productos y tanques (GRIFO-28)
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
- `inventario/tests_islas.py`: árbol de solo lectura para el cajero, registro de islas,
  surtidores y mangueras, errores 400/409/422 en su campo, valores límite del número de
  manguera y permisos.
- `inventario/tests_catalogo.py`: productos (listado, filtro, alta, precio con valores límite,
  historial, edición, 404) y tanques (alta, regla de niveles, errores de campo traducidos,
  edición, permisos), y que los decimales lleguen como `Decimal`.

## Lo que viene

Las pantallas reales llegan en sus propias historias: acceso (GRIFO-20), mantenimiento de
tanques y productos (GRIFO-28), islas (GRIFO-34), punto de venta (GRIFO-46), cierre de
turno (GRIFO-52), clientes (GRIFO-60), indicadores (GRIFO-65) y exportaciones (GRIFO-66).
