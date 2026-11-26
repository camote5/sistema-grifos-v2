# Catálogo estándar de combustibles

**Fecha:** 25/11/26

## Intención

Que cada combustible tenga **una sola identidad** en todo el sistema (API, `ms-precios`, analítica, IA, panel,
terminal y scripts de datos), elegida de un **catálogo fijo**. El administrador ya no escribe el nombre, el
código, la unidad ni la letra de ramal de un combustible: **lo elige de una lista ya cargada**.

Por qué (usuario, 25/11/26): «estandarizar los combustibles (nombres) que usamos en el sistema para evitar
errores al comparar y tomar precios de los micro servicios con MS-precios»; «al momento de crear un nuevo
combustible la opción esté pre cargada (combustible/tanque), así evitamos que los administradores inventen nada,
estandarizamos y jalamos los precios directo de la API».

Hoy la API y `ms-precios` se emparejan por un **código libre** (`001`…`005`) que escribe quien crea el producto, y
los nombres son ambiguos: «Regular» puede ser Gasolina Regular o Gasohol Regular, que Petroperú publica como
productos distintos y con otro precio.

## Metas

1. Un **catálogo de 8 combustibles** con clave única, dentro de la base de la API.
2. Crear un combustible = **habilitar** una clave del catálogo. La API no acepta combustibles inventados, se
   llamen como se llamen y vengan de donde vengan (panel, scripts, llamada directa).
3. La API y `ms-precios` se emparejan **por clave**, no por código libre.
4. Los 5 combustibles que existen se enlazan a su clave y toman el nombre oficial, sin perder ventas ni historial.
5. El panel muestra una lista para elegir; la terminal muestra el nombre corto.

## No-metas

- Productos de **tienda** (lubricantes, balones de GLP, urea): siguen libres, como hoy.
- GNL y otros combustibles futuros: se agregan después con una fila nueva del catálogo.
- Catálogo editable desde el panel: cambia solo con una migración.
- Combustibles por sede (qué sede vende qué): hoy una sede vende lo que tiene en sus tanques; no cambia.
- Multisede (un administrador por sede).

## Anti-metas

- Que una migración falle o borre datos porque una base tiene combustibles con otros nombres o códigos.
- Que un precio de `ms-precios` caiga en el combustible equivocado.
- Que la API dependa de `ms-precios` para habilitar un combustible.

## Enfoques considerados

| Enfoque | A favor | En contra |
|---|---|---|
| **A. Catálogo en la API; el combustible se habilita desde él** (elegido) | Nadie inventa nada, ni por el panel ni por la API; agregar uno es una fila | Toca API, `ms-precios`, panel y scripts |
| B. Lista fija solo en el panel | Cambio pequeño | La API sigue aceptando cualquier cosa; el cruce con `ms-precios` sigue dependiendo de un código libre |
| C. `ms-precios` es dueño del catálogo | Una sola fuente | La API no podría crear combustibles con `ms-precios` caído |

El usuario eligió **A** el 25/11/26.

## El catálogo

| Clave | Código | Nombre oficial | Nombre corto | Unidad | Letra de ramal | Fuente en `ms-precios` (tabla, columna, unidad) |
|---|---|---|---|---|---|---|
| `GLP` | `001` | GLP vehicular | GLP | GAL | G | `PAGINA_1`, `GLP`, `KG` |
| `GASOHOL_REGULAR` | `002` | Gasohol Regular | Regular | GAL | R | `ADENDA_1`, `GASOHOL REGULAR`, `GAL` |
| `GASOHOL_PREMIUM` | `003` | Gasohol Premium | Premium | GAL | P | `ADENDA_1`, `GASOHOL PREMIUM`, `GAL` |
| `GNV` | `004` | GNV | GNV | M3 | N | — (manual) |
| `DIESEL_B5_S50` | `005` | Diésel B5 S-50 | Diésel | GAL | D | `ADENDA_1`, `DIESEL B5 UV S-50`, `GAL` |
| `GASOLINA_REGULAR` | `006` | Gasolina Regular | Gasolina Regular | GAL | E | `PAGINA_1`, `GASOLINA REGULAR`, `GAL` |
| `GASOLINA_PREMIUM` | `007` | Gasolina Premium | Gasolina Premium | GAL | X | `PAGINA_1`, `GASOLINA PREMIUM`, `GAL` |
| `DIESEL_B5_S50_ADITIVADO` | `008` | Diésel B5 S-50 aditivado | Diésel Plus | GAL | M | `ADENDA_1`, `DIESEL B5 UV S-50`, `GAL` (mismo costo que el diésel; el dueño le pone más margen) |

Decisiones del usuario: usar el catálogo de 5 actuales + gasolinas sin etanol + diésel aditivado (25/11/26).
Los códigos `001`–`005` son los que ya usan la demo y `ms-precios`.

## Diseño

### 1. Base de la API — migración `V30__catalogo_de_combustibles.sql`

- Tabla `combustible`: `clave varchar(30) PRIMARY KEY`, `codigo varchar(10) UNIQUE NOT NULL`, `nombre varchar(60)
  NOT NULL`, `nombre_corto varchar(20) NOT NULL`, `unidad varchar(3) NOT NULL`, `letra_ramal char(1) NOT NULL`,
  `orden smallint NOT NULL`. Con las 8 filas de arriba.
- `producto.combustible_clave varchar(30) REFERENCES combustible(clave)`, con índice único parcial (`WHERE
  combustible_clave IS NOT NULL`): una clave la tiene un solo producto.
- **Enlace de lo que ya existe.** Un producto `COMBUSTIBLE` se enlaza a una clave si su nombre, sin tildes y en
  minúsculas, es uno de estos y su unidad coincide con la del catálogo:

  | Clave | Nombres que se reconocen |
  |---|---|
  | `GLP` | `glp`, `glp vehicular` |
  | `GASOHOL_REGULAR` | `regular`, `gasohol regular` |
  | `GASOHOL_PREMIUM` | `premium`, `gasohol premium` |
  | `GNV` | `gnv` |
  | `DIESEL_B5_S50` | `diesel b5`, `diesel b5 s-50`, `diesel` |
  | `GASOLINA_REGULAR` | `gasolina regular` |
  | `GASOLINA_PREMIUM` | `gasolina premium` |

  Si dos productos coinciden con la misma clave, se enlaza el activo de menor `id` y el otro queda sin clave.
- A cada producto enlazado se le pone el **nombre oficial**. Su **código y su letra de ramal no se tocan** (los
  ramales ya llevan esa letra en su código, `P-R-1`).
- Un combustible que no se reconoce (p. ej. «Gasohol 90» de una base de pruebas) **queda como está, sin clave**: la
  migración no falla. Ver «Combustibles sin clave».
- `analitica.producto` (vista) gana la columna `combustible_clave` al final (`CREATE OR REPLACE VIEW`).
- No hay `CHECK` que obligue la clave: lo impide el servicio, para no romper bases con combustibles antiguos.

### 2. API

| Ruta | Cambio |
|---|---|
| `GET /api/v1/combustibles/catalogo` (ADMIN, DUENO) | Nuevo. Las 8 entradas en `orden`: `clave`, `codigo`, `nombre`, `nombreCorto`, `unidad`, `letraRamal`, `habilitado`, `productoId` |
| `POST /api/v1/productos` con `tipo: COMBUSTIBLE` | Exige `combustible` (clave). Código, nombre, unidad y letra salen del catálogo; los que vengan en el cuerpo se ignoran. Sin clave: 400 «Elige el combustible del catálogo». Clave inexistente: 400. Clave ya habilitada: 409 «Gasohol Regular ya está habilitado». Si el código o la letra del catálogo ya los usa otro producto: 409 con el nombre de ese producto |
| `POST /api/v1/productos` con `tipo: TIENDA` | Sin cambios. `combustible` no se admite (400) |
| `PUT /api/v1/productos/{id}` de un combustible con clave | Solo cambia `activo`. Cambiar nombre, código o unidad: 409 «Los datos de un combustible salen del catálogo» |
| `PUT /api/v1/productos/{id}` de un combustible **sin clave** | Admite `combustible` (clave libre y de la misma unidad): lo enlaza y le pone el nombre oficial; conserva su código y su letra. Es la forma de estandarizar un combustible antiguo |
| `ProductoResponse` | Gana `combustible` (clave o null) y `nombreCorto` (del catálogo; para tienda o sin clave, el nombre) |

- **Precio al crear:** con `ms-precios` activo (`GRIFO_PRECIOS_URL`), el `precio` del cuerpo se ignora y, al habilitar,
  la API pide una reconciliación inmediata (`SincronizadorDePrecios.reconciliar(false)`, sin esperar los 10 min).
  Sin `ms-precios` (desarrollo, pruebas), el `precio` inicial sigue funcionando como hoy.
- **Emparejar con `ms-precios`:** el sincronizador busca el producto **por clave** (`combustible_clave =
  p.producto()`), y si no hay, por código (compatibilidad con un `ms-precios` anterior). Un precio de una clave del
  catálogo que no está habilitada no es un error: se anota en `debug`, no en `warn`.
- Historial de configuración: habilitar y estandarizar quedan registrados como hoy («Producto … registrado»).

### 3. `ms-precios` — migración `V5__catalogo_de_combustibles.sql`

- `producto.codigo` pasa a ser la **clave**: `001`→`GLP`, `002`→`GASOHOL_REGULAR`, `003`→`GASOHOL_PREMIUM`,
  `004`→`GNV`, `005`→`DIESEL_B5_S50`; y el nombre, el oficial. Los precios publicados y los cálculos apuntan al `id`,
  así que no cambian.
- Se agregan `GASOLINA_REGULAR`, `GASOLINA_PREMIUM` y `DIESEL_B5_S50_ADITIVADO` (`AUTOMATICO`) con su
  `fuente_producto` (tabla de arriba) y un `parametro` por sede con los mismos valores iniciales que los demás.
- `ms-precios` **calcula y publica los 8** para cada sede (el GNV, manual). La API aplica solo los habilitados; al
  habilitar uno, su precio ya existe. No hace falta que `ms-precios` sepa qué está habilitado.
- Sus rutas con producto (`/parametros/{sede}/{producto}`, `/precios/manual`, `/precios/emergencia`) pasan a usar la
  clave. Ningún cliente las usa todavía salvo `datos/semillas/precios_iniciales.py`, que se actualiza.

### 4. Panel y terminal (React)

- **Nuevo combustible** (`NuevoProducto.tsx`): al elegir tipo Combustible, un desplegable «Combustible» con las
  entradas no habilitadas del catálogo; debajo, solo lectura, su unidad, código y letra de ramal. Sin campos de
  nombre, código ni precio. Si las 8 están habilitadas: «Todos los combustibles del catálogo ya están habilitados».
  Tipo Tienda: el formulario de hoy.
- **Detalle de un combustible**: nombre, código y unidad en solo lectura; solo se puede activar o desactivar.
  Un combustible sin clave muestra el aviso «Sin estandarizar: no recibe precios automáticos» y un desplegable para
  enlazarlo.
- **Tanque**: el formulario ya elige el combustible de una lista; muestra el nombre oficial. Sin más cambios.
- **Terminal**: los botones de combustible usan `nombreCorto`.
- Los tipos se regeneran desde el OpenAPI de la API.

### 5. Combustibles sin clave

Un combustible antiguo que la migración no reconoce sigue vendiéndose con su precio de empresa, pero **no recibe
precios de `ms-precios`**. El panel lo marca y el administrador lo enlaza a una clave (sección 2). En la demo no hay
ninguno: los 5 se reconocen.

### 6. Scripts, IA, analítica y documentación

- `datos/semillas/banco_de_pruebas.py` (y `banco_completo.py`, en su rama): crean los combustibles por clave y los
  buscan por clave. Sus listas `PRODUCTOS` pasan a ser claves del catálogo.
- IA (`ia/asistente/modelo.py`): sus palabras («regular», «premium», «diésel», «glp», «gnv») siguen sirviendo porque
  los nombres oficiales las contienen; se agrega una prueba con los nombres nuevos.
- Analítica: sus pruebas dejan «Gasohol 90» por nombres del catálogo.
- Documentación: `docs/v2/backend.md` (sección nueva), `precios/README.md`, `datos/semillas/README.md`,
  `docs/v2/frontend.md` si describe el formulario.

### 7. Despliegue

API y `ms-precios` se despliegan juntos (el autodespliegue construye los dos). Orden indiferente: una API nueva con
un `ms-precios` anterior empareja por código; una API anterior con un `ms-precios` nuevo no reconoce las claves, deja
los precios como están y avisa, sin romper ventas.

## Restricciones

- Migraciones nuevas, sin editar las existentes: `V30` en `datos/migraciones/`, `V5` en `precios/`.
- La lógica va en `api/`; `ms-precios` solo en su base. Sin credenciales en el código.
- Pruebas contra una base temporal vacía. Las pruebas de la API que crean combustibles por `POST /productos` (2
  archivos) pasan a usar claves; las que crean `Producto` directo por repositorio no cambian.
- Identificadores en español sin tildes; las claves, en mayúsculas con guion bajo.

## Qué queda al criterio de quien construya

- Nombres de clases (`Combustible`, `CombustibleRepository`, `CatalogoController`…).
- Cómo normalizar nombres en SQL para el enlace (p. ej. `translate(lower(nombre), 'áéíóú', 'aeiou')`).
- El aspecto exacto del desplegable y de los avisos del panel, con los componentes que ya existen.

## Decisiones mías (para revisar)

- Letras de ramal nuevas: `E` (Gasolina Regular), `X` (Gasolina Premium), `M` (Diésel aditivado).
- Nombres cortos: «Diésel Plus» para el aditivado; las gasolinas conservan el nombre completo para no confundirse con
  el gasohol.
- El combustible enlazado **conserva su código y su letra** aunque no sean los del catálogo.
- `ms-precios` publica los 8 siempre; la API ignora los no habilitados.
- Catálogo solo modificable por migración.
