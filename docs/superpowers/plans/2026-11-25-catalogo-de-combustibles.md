# Catálogo estándar de combustibles — Plan de implementación

**Fecha:** 25/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que un combustible solo se pueda crear eligiéndolo de un catálogo fijo de 8, y que la API y
`ms-precios` se emparejen por la clave de ese catálogo.

**Arquitectura:** tabla `combustible` en la base de la API (migración V30) y `producto.combustible_clave`. El
servicio de productos habilita desde el catálogo y bloquea los datos libres. `ms-precios` renombra sus códigos a
las claves (V5) y publica los 8; el sincronizador de la API busca por clave. El panel elige de una lista.

**Stack:** Spring Boot 4.2 / Java 25, PostgreSQL 17 + Flyway, React 19 + TypeScript (pnpm), Python 3 (semillas).

**Spec:** [`docs/superpowers/specs/2026-11-25-catalogo-de-combustibles-design.md`](../specs/2026-11-25-catalogo-de-combustibles-design.md)

## Global Constraints (Restricciones globales)

- Migraciones nuevas, nunca editar las existentes: `datos/migraciones/V30__catalogo_de_combustibles.sql` (API) y
  `precios/src/main/resources/db/migration/V5__catalogo_de_combustibles.sql` (ms-precios).
- El catálogo, exacto (clave, código, nombre, nombre corto, unidad, letra, orden):

  | clave | codigo | nombre | nombre_corto | unidad | letra_ramal | orden |
  |---|---|---|---|---|---|---|
  | `GLP` | `001` | GLP vehicular | GLP | GAL | G | 1 |
  | `GASOHOL_REGULAR` | `002` | Gasohol Regular | Regular | GAL | R | 2 |
  | `GASOHOL_PREMIUM` | `003` | Gasohol Premium | Premium | GAL | P | 3 |
  | `GNV` | `004` | GNV | GNV | M3 | N | 4 |
  | `DIESEL_B5_S50` | `005` | Diésel B5 S-50 | Diésel | GAL | D | 5 |
  | `GASOLINA_REGULAR` | `006` | Gasolina Regular | Gasolina Regular | GAL | E | 6 |
  | `GASOLINA_PREMIUM` | `007` | Gasolina Premium | Gasolina Premium | GAL | X | 7 |
  | `DIESEL_B5_S50_ADITIVADO` | `008` | Diésel B5 S-50 aditivado | Diésel Plus | GAL | M | 8 |

- Nombres que la migración reconoce (sin tildes, en minúsculas, y con la misma unidad del catálogo): `GLP` ←
  `glp`, `glp vehicular`; `GASOHOL_REGULAR` ← `regular`, `gasohol regular`; `GASOHOL_PREMIUM` ← `premium`,
  `gasohol premium`; `GNV` ← `gnv`; `DIESEL_B5_S50` ← `diesel b5`, `diesel b5 s-50`, `diesel`;
  `GASOLINA_REGULAR` ← `gasolina regular`; `GASOLINA_PREMIUM` ← `gasolina premium`.
- Un combustible enlazado **conserva su código y su letra de ramal**; solo cambia su nombre al oficial.
- Mensajes exactos: «Elige el combustible del catálogo» (400), «<nombre> ya está habilitado» (409), «Los datos de un
  combustible salen del catálogo» (409).
- Productos `TIENDA`: sin cambios.
- Lógica solo en `api/`; `ms-precios` solo en su base. `BigDecimal` para dinero. Sin credenciales en el código.
- Pruebas contra bases temporales vacías (`grifo_v2_pruebas`, `grifo_precios_pruebas`), nunca la de desarrollo.
- Commits `V2: <qué cambia, en minúsculas>` con la línea `Co-Authored-By`. Ramas y PR hacia `develop`; nunca merge local.

## Review Focus (Foco de revisión)

1. **Una base con combustibles antiguos** («Gasohol 90», dos productos llamados «Regular», un «Diesel» en litros) →
   la migración no falla, enlaza a lo sumo uno por clave y deja el resto sin clave. (Tarea 1.)
2. **El código o la letra del catálogo ya los usa otro producto** al habilitar → 409 que nombra a ese producto, sin
   crear nada a medias. (Tarea 2.)
3. **Un precio de `ms-precios` para una clave no habilitada** → se ignora en silencio (`debug`) y se aplica al
   habilitarla, sin esperar 10 minutos. (Tarea 3.)
4. **API nueva con `ms-precios` anterior** (manda `002`) y al revés (API anterior recibe `GASOHOL_REGULAR`) → ninguna
   combinación rompe ventas ni cruza precios. (Tarea 3 y Tarea 4.)
5. **Un combustible sin clave** sigue vendiéndose con su precio de empresa y el panel lo marca. (Tarea 2 y Tarea 5.)

---

## Estructura de archivos

```
datos/migraciones/V30__catalogo_de_combustibles.sql
api/src/main/java/pe/edu/tecsup/grifo/producto/
  Combustible.java, CombustibleRepository.java          catálogo (solo lectura)
  CatalogoDeCombustibles.java                            habilitar y enlazar
  CatalogoController.java, dto/CombustibleResponse.java  GET /api/v1/combustibles/catalogo
  Producto.java, ProductoRepository.java, ProductoService.java, dto/{ProductoRequest,ProductoActualizacion,ProductoResponse}.java
  SincronizadorDePrecios.java
precios/src/main/resources/db/migration/V5__catalogo_de_combustibles.sql
front/panel/src/secciones/combustibles/{NuevoProducto,DetalleProducto}.tsx, consultas del catálogo
front/terminal/src/pantallas/venta/*  (nombreCorto)
datos/semillas/{banco_de_pruebas,precios_iniciales}.py
```

---

### Task 1: Migración V30 y catálogo en la API

**Files:**
- Create: `datos/migraciones/V30__catalogo_de_combustibles.sql`
- Create: `api/.../producto/Combustible.java` (entidad de solo lectura, `@Id String clave`),
  `api/.../producto/CombustibleRepository.java` (`List<Combustible> findAllByOrderByOrden()`)
- Modify: `api/.../producto/Producto.java` (campo `combustibleClave`, columna `combustible_clave`; métodos
  `getCombustibleClave()`, `enlazarCombustible(Combustible c)` que pone la clave y el nombre oficial),
  `api/.../producto/ProductoRepository.java` (`Optional<Producto> findByCombustibleClave(String clave)`)
- Modify: `api/src/test/java/pe/edu/tecsup/grifo/GrifoApiApplicationTests.java` (cantidad de tablas: +1)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/producto/CatalogoDeCombustiblesMigracionTest.java`

**Interfaces:**
- Produces (SQL): tabla `combustible` con las 8 filas; `producto.combustible_clave`; índice único parcial
  `ux_producto_combustible` (`WHERE combustible_clave IS NOT NULL`); función
  `enlazar_combustibles() RETURNS integer` (enlaza los productos `COMBUSTIBLE` sin clave según los nombres
  reconocidos, les pone el nombre oficial y devuelve cuántos enlazó); la migración la llama una vez;
  `CREATE OR REPLACE VIEW analitica.producto AS SELECT id, codigo, nombre, unidad, combustible_clave FROM producto`.
- La función existe para poder probar el enlace sobre datos antiguos: las pruebas insertan productos y la llaman.

- [ ] **Step 1: Escribir las pruebas que fallan** (`@SpringBootTest @Transactional`, con `JdbcTemplate`)

```java
@Test void el_catalogo_tiene_las_ocho_claves_en_orden() {
    assertThat(jdbc.queryForList("SELECT clave FROM combustible ORDER BY orden", String.class)).containsExactly(
        "GLP", "GASOHOL_REGULAR", "GASOHOL_PREMIUM", "GNV", "DIESEL_B5_S50",
        "GASOLINA_REGULAR", "GASOLINA_PREMIUM", "DIESEL_B5_S50_ADITIVADO");
    assertThat(jdbc.queryForMap("SELECT codigo, nombre_corto, unidad, letra_ramal FROM combustible WHERE clave = 'DIESEL_B5_S50_ADITIVADO'"))
        .containsEntry("codigo", "008").containsEntry("nombre_corto", "Diésel Plus").containsEntry("unidad", "GAL").containsEntry("letra_ramal", "M");
}
@Test void enlaza_por_nombre_y_pone_el_nombre_oficial_sin_tocar_codigo_ni_letra() {
    // inserta ('ZZ-9', 'Diésel B5', COMBUSTIBLE, GAL, letra 'Q'); llama enlazar_combustibles()
    // → combustible_clave = DIESEL_B5_S50, nombre = 'Diésel B5 S-50', codigo = 'ZZ-9', letra_ramal = 'Q'
}
@Test void un_combustible_desconocido_queda_sin_clave() { /* 'Gasohol 90' → clave NULL, nombre intacto */ }
@Test void la_unidad_debe_coincidir() { /* 'Diesel' en L → sin clave */ }
@Test void dos_con_el_mismo_nombre_enlaza_el_activo_de_menor_id() { /* dos 'Regular' → uno con clave, el otro NULL; no lanza */ }
@Test void no_reenlaza_una_clave_ya_tomada() { /* ya hay un producto con GLP; otro 'GLP' nuevo queda sin clave */ }
@Test void la_tienda_no_se_enlaza() { /* producto TIENDA llamado 'Premium' → NULL */ }
@Test void la_vista_de_analitica_expone_la_clave() { /* SELECT combustible_clave FROM analitica.producto no falla */ }
```

- [ ] **Step 2: Correr** — Run: `cd api && ./mvnw -q test -Dtest=CatalogoDeCombustiblesMigracionTest` — Expected: FAIL.
- [ ] **Step 3: Escribir la migración y las clases.** Normalizar con
  `translate(lower(btrim(nombre)), 'áéíóúÁÉÍÓÚ', 'aeiouaeiou')`. La función enlaza clave por clave, tomando el
  candidato activo de menor `id` (si no hay activo, el de menor `id`) y solo si la clave está libre.
- [ ] **Step 4: Correr toda la suite** — Run: `cd api && ./mvnw -q verify` — Expected: todas pasan.
- [ ] **Step 5: Commit** — `git commit -m "V2: catalogo de combustibles en la base y enlace de los existentes (v30)"`

---

### Task 2: Habilitar desde el catálogo y bloquear los datos libres

**Files:**
- Create: `api/.../producto/CatalogoDeCombustibles.java`, `api/.../producto/CatalogoController.java`,
  `api/.../producto/dto/CombustibleResponse.java`
- Modify: `api/.../producto/dto/ProductoRequest.java` (campo `String combustible`; `codigo` y `nombre` dejan de ser
  obligatorios cuando `tipo` es `COMBUSTIBLE`), `dto/ProductoActualizacion.java` (campo `String combustible`),
  `dto/ProductoResponse.java` (campos `String combustible`, `String nombreCorto`),
  `api/.../producto/ProductoService.java` (`crear`, `actualizar`, `listar`, `buscar`)
- Modify: `api/src/test/java/pe/edu/tecsup/grifo/tanque/RamalesDeTanqueTest.java`,
  `api/src/test/java/pe/edu/tecsup/grifo/correccion/CorreccionConfiguracionTest.java` (crean combustibles por la API:
  pasan a enviar `combustible`)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/producto/CatalogoDeCombustiblesTest.java`

**Interfaces:**
- Consumes: `Combustible`, `CombustibleRepository.findAllByOrderByOrden()`, `Producto.enlazarCombustible`,
  `ProductoRepository.findByCombustibleClave` (Tarea 1).
- Produces:
  - `record CombustibleResponse(String clave, String codigo, String nombre, String nombreCorto, String unidad,
    String letraRamal, boolean habilitado, Integer productoId)`
  - `GET /api/v1/combustibles/catalogo` (ADMIN, DUENO) → `List<CombustibleResponse>` en `orden`. `habilitado` =
    existe un producto con esa clave (activo o no).
  - `Producto CatalogoDeCombustibles.habilitar(String clave)` — crea el producto con código, nombre, unidad y letra
    del catálogo. Lanza `CampoObligatorioException`/400 si la clave es nula o no existe, `DatoDuplicadoException`/409
    si ya está habilitada o si el código o la letra los usa otro producto.
  - `void CatalogoDeCombustibles.enlazar(Producto producto, String clave)` — para un combustible sin clave: exige
    clave libre y misma unidad (422 «La unidad de <producto> no coincide con la de <nombre>»).
  - `ProductoResponse.nombreCorto`: el del catálogo; sin clave o `TIENDA`, el nombre del producto.

- [ ] **Step 1: Escribir las pruebas que fallan** (MockMvc, como `ProductoControllerTest`)

```java
@Test void el_catalogo_lista_ocho_y_marca_los_habilitados() { /* tras habilitar GLP: habilitado true y productoId; el resto false */ }
@Test void habilitar_toma_todo_del_catalogo() {
    // POST {tipo: COMBUSTIBLE, combustible: GASOLINA_REGULAR, nombre: "Inventado", codigo: "XX", letraRamal: "Z"}
    // → 201; codigo "006", nombre "Gasolina Regular", unidad "GAL", letraRamal "E", combustible "GASOLINA_REGULAR", nombreCorto "Gasolina Regular"
}
@Test void sin_clave_es_400() { /* detail "Elige el combustible del catálogo" */ }
@Test void una_clave_inexistente_es_400() { }
@Test void habilitar_dos_veces_es_409() { /* detail "Gasolina Regular ya está habilitado" */ }
@Test void si_el_codigo_del_catalogo_ya_lo_usa_otro_producto_es_409_y_no_crea_nada() { /* producto TIENDA con codigo 007 → habilitar GASOLINA_PREMIUM: 409 que contiene el nombre de ese producto; sigue sin habilitar */ }
@Test void si_la_letra_ya_la_usa_otro_combustible_es_409() { }
@Test void tienda_sigue_libre_y_no_admite_clave() { /* POST TIENDA con codigo/nombre → 201; con combustible → 400 */ }
@Test void un_combustible_con_clave_no_cambia_de_nombre_codigo_ni_unidad() { /* PUT nombre distinto → 409 "Los datos de un combustible salen del catálogo"; PUT solo activo=false → 200 */ }
@Test void un_combustible_sin_clave_se_enlaza_y_conserva_codigo_y_letra() { /* 'Gasohol 90' (repositorio) → PUT {nombre: actual, combustible: GASOHOL_REGULAR} → nombre "Gasohol Regular", mismo codigo y letra */ }
@Test void enlazar_exige_la_misma_unidad_y_clave_libre() { /* combustible en L → 422; clave ya tomada → 409 */ }
@Test void un_combustible_sin_clave_sigue_vendiendose() { /* venta con su precio de empresa → 201 */ }
@Test void solo_admin_y_dueno_ven_el_catalogo() { /* OPERADOR → 403 */ }
```

- [ ] **Step 2: Correr** — Run: `./mvnw -q test -Dtest=CatalogoDeCombustiblesTest` — Expected: FAIL.
- [ ] **Step 3: Implementar.** En `ProductoService.crear`: si `tipo` es `COMBUSTIBLE`, delega en
  `CatalogoDeCombustibles.habilitar` y conserva el resto del método (precio inicial, historial). El precio del cuerpo
  solo se guarda si `ms-precios` no está activo (`ClientePrecios.activo()`).
- [ ] **Step 4: Correr toda la suite** — Run: `./mvnw -q verify` — Expected: todas pasan (incluidas las dos pruebas
  modificadas).
- [ ] **Step 5: Commit** — `git commit -m "V2: un combustible solo se habilita desde el catalogo"`

---

### Task 3: El sincronizador empareja por clave

**Files:**
- Modify: `api/.../producto/SincronizadorDePrecios.java` (búsqueda del producto en `aplicarLista` y en
  `hayDesconocidosQueYaExisten`), `api/.../producto/ProductoService.java` (tras habilitar con `ms-precios` activo:
  `sincronizador.reconciliar(false)` después del commit)
- Modify: `api/src/test/resources/precios/vigentes.json` y `api/.../producto/ContratoConMsPreciosTest.java` (claves)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/producto/SincronizadorPorClaveTest.java`

**Interfaces:**
- Consumes: `ProductoRepository.findByCombustibleClave` (Tarea 1), `CombustibleRepository` (Tarea 1).
- Produces: regla de búsqueda `productos.findByCombustibleClave(p.producto()).or(() ->
  productos.findByCodigo(p.producto()))`. Si no hay producto y `p.producto()` es una clave del catálogo: `log.debug`
  y **no** entra a `desconocidos` como aviso; la sede desconocida sigue avisando como hoy.

- [ ] **Step 1: Pruebas que fallan** (`MockRestServiceServer` sobre `ClientePrecios`, como las del PR #37)

```java
@Test void aplica_un_precio_que_llega_por_clave() { /* {sede E01, producto GASOHOL_REGULAR, 17.33} → vigente de E01 del producto con esa clave */ }
@Test void sigue_aceptando_el_codigo_de_un_ms_precios_anterior() { /* producto "002" → mismo producto */ }
@Test void la_clave_gana_aunque_el_codigo_sea_otro() { /* producto enlazado con codigo "ZZ-9" y clave DIESEL_B5_S50 recibe el precio de DIESEL_B5_S50 */ }
@Test void una_clave_no_habilitada_se_ignora_sin_aviso() { /* GASOLINA_PREMIUM sin habilitar → 0 aplicados, sin WARN (OutputCaptureExtension) */ }
@Test void al_habilitar_un_combustible_llega_su_precio_al_instante() { /* ms-precios ya trae GASOLINA_PREMIUM 16.50 → POST habilitar → vigente de la estación = 16.50 sin esperar al programado */ }
@Test void un_precio_no_cae_en_un_combustible_sin_clave_por_tener_el_mismo_nombre() { /* 'Gasohol 90' sin clave no recibe GASOHOL_REGULAR */ }
```

- [ ] **Step 2: Correr** — Expected: FAIL. **Step 3: Implementar.**
- [ ] **Step 4: Correr toda la suite** — Run: `./mvnw -q verify` — Expected: todas pasan.
- [ ] **Step 5: Commit** — `git commit -m "V2: la api empareja los precios de ms-precios por la clave del combustible"`

---

### Task 4: ms-precios usa las claves y publica los ocho

**Files:**
- Create: `precios/src/main/resources/db/migration/V5__catalogo_de_combustibles.sql`
- Modify: las 9 clases de prueba de `precios/src/test` que usan `"001"`…`"005"` (reemplazo mecánico por la clave) y
  sus recursos; `precios/README.md`; `datos/semillas/precios_iniciales.py`
- Test: `precios/src/test/java/pe/edu/tecsup/grifo/precios/CatalogoDeCombustiblesTest.java`

**Interfaces:**
- Produces (SQL): `producto.codigo` y `nombre` actualizados (`001`→`GLP` «GLP vehicular», `002`→`GASOHOL_REGULAR`
  «Gasohol Regular», `003`→`GASOHOL_PREMIUM` «Gasohol Premium», `004`→`GNV` «GNV», `005`→`DIESEL_B5_S50` «Diésel B5
  S-50»); altas `GASOLINA_REGULAR`, `GASOLINA_PREMIUM`, `DIESEL_B5_S50_ADITIVADO` (`AUTOMATICO`) con `fuente_producto`
  (`PAGINA_1`/`GASOLINA REGULAR`/`GAL`; `PAGINA_1`/`GASOLINA PREMIUM`/`GAL`; `ADENDA_1`/`DIESEL B5 UV S-50`/`GAL`) y un
  `parametro` por sede existente con `0.20, 1.50, 0.30, 0.01, 1.00, 1.50, 12`. Si `producto.codigo` es más corto que
  30 caracteres, ampliarlo a `varchar(30)`.
- El campo `producto` de `GET /api/v1/precios/vigentes` y de los eventos pasa a traer la clave. Las rutas con
  `{producto}` reciben la clave.

- [ ] **Step 1: Pruebas que fallan**

```java
@Test void los_codigos_son_las_claves_del_catalogo() { /* SELECT codigo FROM producto ORDER BY id → las 8 claves */ }
@Test void los_precios_ya_publicados_siguen_apuntando_a_su_producto() { /* publicar Regular antes y después no cambia de id */ }
@Test void calcula_los_tres_nuevos_con_la_lista_comb_84() {
    // E01: GASOLINA_REGULAR 14.8217+1.70 → 16.53; GASOLINA_PREMIUM 15.3353+1.70 → 17.04; DIESEL_B5_S50_ADITIVADO 20.1072+1.70 → 21.81
}
@Test void vigentes_entrega_la_clave() { /* GET /precios/vigentes → producto "GASOHOL_REGULAR" */ }
@Test void los_parametros_se_cambian_por_clave() { /* PUT /parametros/E01/DIESEL_B5_S50_ADITIVADO margen 2.30 → precio 22.61 */ }
```

- [ ] **Step 2: Correr** — Run: `cd precios && ./mvnw -q test -Dtest=CatalogoDeCombustiblesTest` — Expected: FAIL.
- [ ] **Step 3: Escribir V5 y actualizar las pruebas existentes** (`"001"`→`"GLP"`, `"002"`→`"GASOHOL_REGULAR"`,
  `"003"`→`"GASOHOL_PREMIUM"`, `"004"`→`"GNV"`, `"005"`→`"DIESEL_B5_S50"`; las que cuentan cálculos por lista pasan de
  4 a 7 automáticos por sede).
- [ ] **Step 4: Correr toda la suite** — Run: `./mvnw -q verify` — Expected: todas pasan.
- [ ] **Step 5: Commit** — `git commit -m "V2: ms-precios usa las claves del catalogo y publica los ocho combustibles"`

---

### Task 5: Panel y terminal

**Files:**
- Modify: `front/compartido/api/esquema.d.ts` (regenerar con `pnpm tipos` contra la API local de las Tareas 1–3),
  `front/panel/src/secciones/combustibles/NuevoProducto.tsx`, `DetalleProducto.tsx`, `Combustibles.test.tsx`
- Create: `front/panel/src/consultas/useCatalogoDeCombustibles.ts` (GET `/api/v1/combustibles/catalogo`)
- Modify: `front/terminal/src/pantallas/venta/` (donde se pinta el nombre del combustible en los botones: usar
  `nombreCorto`)

**Interfaces:**
- Consumes: `GET /api/v1/combustibles/catalogo` → `CombustibleResponse[]`; `POST /api/v1/productos`
  `{tipo: 'COMBUSTIBLE', combustible}`; `PUT /api/v1/productos/{id}` `{nombre, combustible}`; `ProductoResponse.combustible`
  y `nombreCorto` (Tarea 2).

- [ ] **Step 1: Pruebas que fallan** (Vitest + Testing Library + MSW, como las del panel)

```ts
it('al elegir Combustible muestra solo los no habilitados del catálogo')            // 8 en el catálogo, 5 habilitados → 3 opciones
it('muestra unidad, código y letra del elegido en solo lectura y no pide nombre, código ni precio')
it('envía {tipo: "COMBUSTIBLE", combustible: "GASOLINA_REGULAR"} y nada más')
it('si no queda ninguno, dice «Todos los combustibles del catálogo ya están habilitados» y no deja guardar')
it('tipo Tienda conserva el formulario de código, nombre y precio')
it('el detalle de un combustible con clave no deja editar nombre, código ni unidad')
it('un combustible sin clave muestra «Sin estandarizar: no recibe precios automáticos» y permite enlazarlo')
it('muestra el 409 de la API tal cual (p. ej. «Gasolina Regular ya está habilitado»)')
```
Y en la terminal: `it('los botones de combustible muestran el nombre corto')` (Regular, no Gasohol Regular).

- [ ] **Step 2: Correr** — Run: `cd front && pnpm --filter @grifo/panel test && pnpm --filter @grifo/terminal test` — Expected: FAIL.
- [ ] **Step 3: Implementar** con los componentes de `@grifo/compartido/ui` que ya usa el formulario.
- [ ] **Step 4: Correr** — Run: `pnpm typecheck && pnpm test && pnpm --filter @grifo/panel build && pnpm --filter
  @grifo/terminal build && pnpm tamano` — Expected: todo pasa y el tamaño sigue dentro del presupuesto.
- [ ] **Step 5: Commit** — `git commit -m "V2: el panel habilita combustibles del catalogo y la terminal usa el nombre corto"`

---

### Task 6: Semillas, analítica, IA y documentación

**Files:**
- Modify: `datos/semillas/banco_de_pruebas.py` (`PRODUCTOS` pasa a `[(clave, precio)]` con `GLP` 7.00,
  `GASOHOL_REGULAR` 20.90, `GASOHOL_PREMIUM` 24.00, `GNV` 2.00; crea con `{"tipo": "COMBUSTIBLE", "combustible":
  clave, "precio": precio}`; busca los existentes por `combustible`; los tanques siguen llamándose `T<codigo>`),
  `datos/semillas/README.md`
- Modify: `analitica/nucleo/pruebas/escenario.py` («Gasohol 90» → «Gasohol Regular») y las aserciones que lo citen
- Create: una prueba en `ia/` (junto a las existentes del asistente) que comprueba que «regular», «premium»,
  «diésel», «glp» y «gnv» siguen reconociendo los productos con los nombres oficiales
- Modify: `docs/v2/backend.md` (sección nueva «4.18 Catálogo de combustibles»), `precios/README.md` (tabla de
  claves), `docs/v2/frontend.md` (formulario de combustible, si lo describe)
- Nota: `banco_completo.py` vive en la rama `datos/v2-banco-completo-y-sede-2`; quien la fusione le aplica el mismo
  cambio (`DIESEL` → clave `DIESEL_B5_S50`, y `TODOS`/`ISLAS` con claves).

- [ ] **Step 1:** Cambiar `banco_de_pruebas.py` y correrlo dos veces contra una API temporal vacía (base temporal +
  `./mvnw spring-boot:run` de esta rama). Expected: las dos pasadas terminan con 0; `GET /api/v1/combustibles/catalogo`
  muestra 4 habilitados; ningún producto `COMBUSTIBLE` sin clave.
- [ ] **Step 2:** `cd analitica && python manage.py test` — Expected: todas pasan.
- [ ] **Step 3:** Correr las pruebas de `ia/` — Expected: todas pasan.
- [ ] **Step 4:** Escribir la documentación.
- [ ] **Step 5: Commit** — `git commit -m "V2: semillas, analitica, ia y documentacion con el catalogo de combustibles"`

---

### Task 7: Verificación en la demo (después de fusionar; en la PC de la demo)

Sin cambios de configuración: el autodespliegue construye la API, `ms-precios` y el panel juntos.

- [ ] **Step 1:** Respaldo previo: `/proyectos/despliegue/scripts/respaldo.sh`.
- [ ] **Step 2:** Tras el despliegue:
  Run: `docker exec grifo_demo_db psql -U grifo -d grifo_v2 -Atc "select codigo, nombre, combustible_clave from producto where tipo='COMBUSTIBLE' order by codigo"`
  Expected: `001|GLP vehicular|GLP`, `002|Gasohol Regular|GASOHOL_REGULAR`, `003|Gasohol Premium|GASOHOL_PREMIUM`,
  `004|GNV|GNV`, `005|Diésel B5 S-50|DIESEL_B5_S50`; ninguno sin clave.
- [ ] **Step 3:** Run: `docker exec grifo_demo_db psql -U grifo -d grifo_precios -Atc "select codigo from producto order by id"`
  Expected: las 8 claves. Y en `grifo_v2`: siguen 8 precios vigentes por estación (4 por sede) con la misma
  `version_precios` o mayor; ninguna venta rechazada en el log de la API.
- [ ] **Step 4:** En el panel: «Nuevo combustible» ofrece Gasolina Regular, Gasolina Premium y Diésel B5 S-50
  aditivado; habilitar el aditivado y comprobar que aparece con precio en menos de un minuto.
