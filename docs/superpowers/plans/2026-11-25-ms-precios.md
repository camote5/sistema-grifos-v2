# ms-precios — Plan de implementación

**Fecha:** 25/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** un servicio aparte, `ms-precios`, que calcula, revisa y publica solo los precios de combustible
de cada sede a partir de la lista de Petroperú, y una API que los copia por sede sin depender de él para vender.

**Arquitectura:** proyecto Spring Boot nuevo en `precios/` con su propia base (`grifo_precios`). Recolectores →
calculador → revisor → publicador → bandeja de salida → notificador hacia la API. La API sincroniza por
aviso y cada 30 s, guarda el precio por estación en `precio_producto` y avisa a las terminales en vivo.

**Stack:** Spring Boot 4.2.0, Java 25, PostgreSQL 17, Flyway, Apache PDFBox 3.0.x, Spring Security
(resource server con JWKS), RestClient, JUnit 5, MockRestServiceServer.

**Spec:** [`docs/superpowers/specs/2026-11-25-ms-precios-design.md`](../specs/2026-11-25-ms-precios-design.md)

## Global Constraints (Restricciones globales)

- Spring Boot `4.2.0`, `<java.version>25</java.version>`, Maven Wrapper, igual que `api/pom.xml`.
- Paquete raíz de `ms-precios`: `pe.edu.tecsup.grifo.precios`. Puerto `8082`.
- Base de `ms-precios`: `grifo_precios`; migraciones en `precios/src/main/resources/db/migration/`. La base de
  la API solo cambia con migraciones nuevas en `datos/migraciones/` (la siguiente es `V29`).
- Dinero con `BigDecimal`/`numeric`: valores de lista `numeric(10,4)`, precios publicados `numeric(10,2)`.
- Sin credenciales en el código. Variables de entorno: `GRIFO_PRECIOS_DB_URL`, `GRIFO_PRECIOS_DB_USER`,
  `GRIFO_PRECIOS_DB_PASSWORD`, `GRIFO_JWKS_URL`, `GRIFO_PRECIOS_CLAVE_SERVICIO`, `GRIFO_API_URL` (en
  `ms-precios`); `GRIFO_PRECIOS_URL` y `GRIFO_PRECIOS_CLAVE_SERVICIO` (en la API). Todas con `.env.example`.
- Cabecera entre servicios: `X-Grifo-Servicio`, comparada en tiempo constante (`MessageDigest.isEqual`).
- Zona horaria de negocio: `America/Lima`. La vigencia «A PARTIR DEL dd.mm.aaaa» rige desde las 00:00 de Lima.
- Valores iniciales (spec, «Decisiones mías»): flete `0.20`, margen `1.50`, margen mínimo `0.30`, redondeo
  `0.01` hacia arriba, cambio máximo `1.00` por publicación y `1.50` por día, salto de lista `12` %, GLP
  `2.0400` kg por galón, planta `CALLAO` para E01 y E02.
- Correspondencia inicial (código API → tabla, columna, unidad): `001` → `PAGINA_1`, `GLP`, `KG`;
  `002` → `ADENDA_1`, `GASOHOL REGULAR`, `GAL`; `003` → `ADENDA_1`, `GASOHOL PREMIUM`, `GAL`;
  `004` → manual; `005` → `ADENDA_1`, `DIESEL B5 UV S-50`, `GAL`.
- Fuentes (URL exactas): página `https://www.petroperu.com.pe/productos/lista-de-precios-en-nuestras-plantas/`;
  SUNAT `https://api.apis.net.pe/v1/tipo-cambio-sunat`; BCRP
  `https://estadisticas.bcrp.gob.pe/estadisticas/series/api/PD04637PD-PD04638PD/json`; er-api
  `https://open.er-api.com/v6/latest/USD`; Brent `https://api.oilpriceapi.com/v1/demo/prices` (si existe
  `GRIFO_OILPRICE_CLAVE`, `https://api.oilpriceapi.com/v1/prices/latest?by_code=BRENT_CRUDE_USD` con
  `Authorization: Token <clave>`). Todas configurables por propiedad.
- Pruebas sin internet: archivos en `precios/src/test/resources/fuentes/` y `MockRestServiceServer`.
- Pruebas contra base temporal vacía (`grifo_precios_pruebas`), nunca contra una base de desarrollo.
- Mensajes al usuario y errores en español; errores HTTP en RFC 9457 (`ProblemDetail`).
- Commits: `V2: <qué cambia, en minúsculas>` (estilo del repo), con la línea `Co-Authored-By`.
- La API **nunca** llama a `ms-precios` durante una venta.

## Review Focus (Foco de revisión)

1. **Petroperú cambia el formato del PDF o quita una columna** → la lista queda `ILEGIBLE` o el cálculo queda
   `RETENIDO` por «Dato presente»; jamás se publica un precio con un valor mal leído. (Tarea 2 y Tarea 5.)
2. **La misma lista se procesa dos veces** (reinicio, dos réplicas, dos revisiones seguidas) → no se duplican
   cálculos ni versiones. (Tarea 3 y Tarea 6.)
3. **La API está caída al publicar** → el evento queda pendiente, se reintenta, y la API se pone al día con
   `desdeVersion` al volver. (Tarea 8 y Tarea 10.)
4. **`ms-precios` caído o lento** → la API sigue cotizando y vendiendo con su último precio; el sincronizador
   no lanza excepción ni bloquea. (Tarea 10.)
5. **Lista con vigencia futura** (publicada la tarde anterior) → el precio no se aplica antes de las 00:00 de
   Lima de su día. (Tarea 6.)

---

## Estructura de archivos

```
precios/
  pom.xml, mvnw, .mvn/, .env.example, README.md, AGENTS.md   (el Dockerfile vive en la demo, Tarea 12)
  src/main/java/pe/edu/tecsup/grifo/precios/
    PreciosApplication.java
    comun/        SeguridadConfig, FiltroDeServicio, ErroresHttp, Fechas
    lista/        LectorListaPetroperu, ListaLeida, ValorLista, Tabla, BuscadorDeColumna, ListaIlegibleException
    fuentes/      ClienteFuentes, RecolectorPetroperu, RecolectorSenales, Programacion
    calculo/      Calculadora, Revisor, EntradaRevision, Revision, Parametro
    precio/       ServicioDePrecios, + entidades y repositorios (Sede, Producto, FuenteProducto, ParametroPrecio,
                  ListaPetroperu, ValorListaEntidad, Senal, Calculo, PrecioPublicado)
    salida/       EventoSalida, Notificador
    web/          PreciosController, CalculosController, ParametrosController, SedesController, FuentesController
  src/main/resources/application.properties, db/migration/V1__modelo_de_precios.sql
  src/test/resources/fuentes/ comb-84-2026.pdf, pagina-listas.html, sunat.json, bcrp.json, er-api.json, oilprice.json
api/ (cambios)
  datos/migraciones/V29__precio_por_sede.sql
  producto/ PrecioProducto, PrecioProductoRepository, ProductoService, SincronizadorDePrecios, ClientePrecios,
            AvisoDePreciosController
  aviso/   EventosDeOperacion.PrecioCambiado (+ estacionId), AvisosEnVivo
  venta/VentaService, playa/PanelTerminalService (precio por estación)
.github/workflows/precios.yml
datos/semillas/precios_iniciales.py
```

---

### Task 1: Proyecto `precios/`, modelo de datos y CI

**Files:**
- Create: `precios/pom.xml` (copiar de `api/pom.xml`: mismo parent, `java.version`, starters actuator,
  data-jpa, flyway, validation, security, oauth2-resource-server, webmvc y sus `-test`, `postgresql`,
  `flyway-database-postgresql`; agregar `org.apache.pdfbox:pdfbox:3.0.6`; `artifactId` `grifo-precios`),
  `precios/mvnw`, `precios/.mvn/wrapper/*` (copiar de `api/`)
- Create: `precios/src/main/java/pe/edu/tecsup/grifo/precios/PreciosApplication.java` (`@SpringBootApplication
  @EnableScheduling`)
- Create: `precios/src/main/resources/application.properties` (`server.port=8082`, datasource desde las
  variables, `spring.jpa.hibernate.ddl-auto=validate`, `spring.jpa.open-in-view=false`,
  `management.endpoint.health.probes.enabled=true`, `spring.jackson.time-zone=America/Lima`)
- Create: `precios/src/main/resources/db/migration/V1__modelo_de_precios.sql`
- Create: `precios/.env.example`, `.github/workflows/precios.yml` (copia de `api.yml` con `paths: ['precios/**',
  '.github/workflows/precios.yml']`, base `grifo_precios`, `working-directory: precios`, variables
  `GRIFO_PRECIOS_DB_*`)
- Test: `precios/src/test/java/pe/edu/tecsup/grifo/precios/ModeloDePreciosTest.java`
- Test: `precios/src/test/resources/application.properties` (`GRIFO_PRECIOS_DB_URL` por defecto
  `jdbc:postgresql://localhost:5433/grifo_precios_pruebas`; `grifo.precios.programacion.activa=false` para que
  los `@Scheduled` no corran en pruebas)

**Interfaces:**
- Produces: tablas de la spec sección 5 con estos nombres y tipos; secuencia `version_precios` (bigint) para la
  versión global; datos iniciales: sedes `E01` «Estación principal» y `E02` «Sede Norte» con planta `CALLAO`;
  productos `001` GLP, `002` Regular, `003` Premium (AUTOMATICO), `004` GNV (MANUAL), `005` Diésel B5
  (AUTOMATICO); `fuente_producto` y `parametro` con los valores de Global Constraints; `ajuste`
  (`kg_por_galon`, `2.0400`).
- Restricciones en SQL: `calculo.resultado IN ('PENDIENTE','APROBADO','RETENIDO','FORZADO','PUBLICADO')`;
  `precio_publicado.origen IN ('AUTOMATICO','MANUAL','FORZADO')`; `lista_petroperu.url` único;
  `UNIQUE (calculo.lista_id, calculo.sede_id, calculo.producto_id)`; `precio_publicado.version` único.
  (`PENDIENTE` = aprobado por el revisor y esperando su vigencia; `PUBLICADO` = ya pasó a `precio_publicado`.)

- [ ] **Step 1: Escribir la prueba que falla**

```java
@SpringBootTest
class ModeloDePreciosTest {
    @Autowired JdbcTemplate jdbc;

    @Test
    void la_migracion_crea_las_tablas_y_los_datos_iniciales() {
        assertThat(jdbc.queryForList("SELECT codigo FROM sede ORDER BY codigo", String.class))
                .containsExactly("E01", "E02");
        assertThat(jdbc.queryForObject("SELECT modo FROM producto WHERE codigo = '004'", String.class))
                .isEqualTo("MANUAL");
        assertThat(jdbc.queryForObject("SELECT columna FROM fuente_producto f JOIN producto p ON p.id = f.producto_id"
                + " WHERE p.codigo = '005'", String.class)).isEqualTo("DIESEL B5 UV S-50");
        assertThat(jdbc.queryForObject("SELECT margen FROM parametro pa JOIN sede s ON s.id = pa.sede_id"
                + " JOIN producto p ON p.id = pa.producto_id WHERE s.codigo = 'E02' AND p.codigo = '002'",
                BigDecimal.class)).isEqualByComparingTo("1.50");
        assertThat(jdbc.queryForObject("SELECT valor FROM ajuste WHERE clave = 'kg_por_galon'", BigDecimal.class))
                .isEqualByComparingTo("2.0400");
    }

    @Test
    void readiness_responde(@Autowired MockMvc mvc) throws Exception {   // con @AutoConfigureMockMvc en la clase
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }
}
```

- [ ] **Step 2: Crear la base temporal y correr la prueba**

Run: `docker exec <contenedor de datos/docker-compose.yml> psql -U grifo -c "CREATE DATABASE grifo_precios_pruebas"`
y `cd precios && ./mvnw -q test -Dtest=ModeloDePreciosTest`
Expected: FAIL (no compila o no existen las tablas).

- [ ] **Step 3: Escribir `pom.xml`, `PreciosApplication`, `application.properties` y `V1__modelo_de_precios.sql`**

La seguridad todavía no existe: en esta tarea basta con permitir `/actuator/health/**` y negar el resto (la
Tarea 7 la completa).

- [ ] **Step 4: Correr la prueba**

Run: `cd precios && ./mvnw -q test -Dtest=ModeloDePreciosTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add precios .github/workflows/precios.yml
git commit -m "V2: proyecto ms-precios con su modelo de datos y ci"
```

---

### Task 2: Lector del PDF de Petroperú

**Files:**
- Create: `precios/src/main/java/pe/edu/tecsup/grifo/precios/lista/{LectorListaPetroperu,ListaLeida,ValorLista,Tabla,BuscadorDeColumna,ListaIlegibleException}.java`
- Ya existe (commit del plan): `precios/src/test/resources/fuentes/comb-84-2026.pdf` (descargado el 25/11/26 de
  `https://www.petroperu.com.pe/Storage/tbl_listas_de_precio/fld_1177_Archivo_file/1750-d1Tu5Jm6Cq0Xg0B.pdf`)
- Test: `precios/src/test/java/pe/edu/tecsup/grifo/precios/lista/LectorListaPetroperuTest.java`

**Interfaces:**
- Produces:
  - `enum Tabla { PAGINA_1, AMAZONIA, ADENDA_1, ADENDA_2 }`
  - `record ValorLista(Tabla tabla, String planta, String columna, BigDecimal valor)`
  - `record ListaLeida(String numero, LocalDate vigenteDesde, List<ValorLista> valores)`
  - `ListaLeida LectorListaPetroperu.leer(byte[] pdf) throws ListaIlegibleException`
  - `Optional<BigDecimal> BuscadorDeColumna.valor(List<ValorLista> valores, Tabla tabla, String planta, String columna)`
    — coincide si la columna leída contiene **todas** las palabras del parámetro (sin tildes, mayúsculas
    indistintas) y la planta es igual (sin tildes, mayúsculas indistintas).

- [ ] **Step 1: Escribir las pruebas que fallan**

```java
class LectorListaPetroperuTest {
    ListaLeida lista = new LectorListaPetroperu().leer(leerRecurso("/fuentes/comb-84-2026.pdf"));

    @Test void lee_numero_y_vigencia() {
        assertThat(lista.numero()).isEqualTo("COMB-84-2026");
        assertThat(lista.vigenteDesde()).isEqualTo(LocalDate.of(2026, 11, 25));
    }

    @ParameterizedTest
    @CsvSource({
        "PAGINA_1, CALLAO,  GLP,              2.9500",
        "PAGINA_1, TALARA,  GLP,              3.6462",
        "PAGINA_1, CALLAO,  PREMIUM,          15.3353",
        "PAGINA_1, CALLAO,  REGULAR,          14.8217",
        "ADENDA_1, CALLAO,  DIESEL B5 UV S-50,20.1072",
        "ADENDA_1, CALLAO,  GASOHOL PREMIUM,  16.3458",
        "ADENDA_1, CALLAO,  GASOHOL REGULAR,  15.6293",
        "ADENDA_1, CONCHAN, GASOHOL REGULAR,  15.6293"})
    void lee_cada_valor_en_su_columna(Tabla tabla, String planta, String columna, BigDecimal esperado) {
        assertThat(BuscadorDeColumna.valor(lista.valores(), tabla, planta, columna)).contains(esperado);
    }

    @Test void diesel_b5_uv_s50_no_se_confunde_con_diesel_b5_s50() {
        assertThat(BuscadorDeColumna.valor(lista.valores(), Tabla.ADENDA_1, "CALLAO", "DIESEL B5 S-50"))
                .isPresent();   // existen las dos; el parámetro "DIESEL B5 UV S-50" debe dar 20.1072 (arriba)
    }

    @Test void un_pdf_sin_tablas_es_ilegible() {
        assertThatThrownBy(() -> new LectorListaPetroperu().leer(pdfConTexto("Hola")))
                .isInstanceOf(ListaIlegibleException.class);
    }
}
```

`pdfConTexto` arma un PDF de una página con PDFBox en la misma prueba.

Nota para `diesel_b5_uv_s50_no_se_confunde`: «contiene todas las palabras» hace que `DIESEL B5 S-50` también
coincida con `DIESEL B5 UV S-50`. Regla de desempate en `BuscadorDeColumna.valor`: entre varias columnas que
coinciden, gana la que tiene **menos palabras** (la más exacta). Agregar la aserción
`valor(..., "DIESEL B5 S-50")` contiene `21.6766`.

- [ ] **Step 2: Correr las pruebas**

Run: `cd precios && ./mvnw -q test -Dtest=LectorListaPetroperuTest`
Expected: FAIL (clases inexistentes).

- [ ] **Step 3: Implementar el lector por posición** (algoritmo de la spec, sección 2)

```
por cada página:
  palabras = PDFTextStripper con writeString sobrescrito → (texto, xMin, xMax, y)
  agrupar palabras en filas por y (tolerancia 2 pt)
  número y vigencia: regex COMB-\d+-\d{4} y VIGENCIA A PARTIR DEL (\d{2}\.\d{2}\.\d{4}) sobre el texto de la página 1
  para cada fila cuyo primer texto es "PLANTAS":
    tabla = PAGINA_1 en la página 1 antes de "LEY DE PROMOCION"; AMAZONIA después; ADENDA_1 si la página dice
            "ADDENDUM N° 1"; ADENDA_2 si "ADDENDUM N° 2"
    encabezados = palabras en las filas entre el título de la tabla y la fila PLANTAS (incluida, sin "PLANTAS"),
                  agrupadas en columnas: dos palabras van a la misma columna si sus rangos x se superponen
                  o distan < 6 pt; nombre = palabras de arriba abajo unidas por espacio
    filas de datos = siguientes filas hasta una que empiece con "IMPUESTOS"
    cada fila: planta = palabras no numéricas al inicio unidas por espacio;
               cada número (\d+\.\d{4}) va a la columna con mayor superposición x
                 (si ninguna se superpone, a la de centro más cercano)
si no hay ninguna tabla, o falta número o vigencia → ListaIlegibleException
```

Los encabezados de la página 1 están en dos alturas («GASOLINA» arriba, «PREMIUM» abajo); el agrupamiento por x
los une en «GASOLINA PREMIUM». Ajustar la tolerancia hasta que pasen todas las filas de la prueba.

- [ ] **Step 4: Correr las pruebas**

Run: `cd precios && ./mvnw -q test -Dtest=LectorListaPetroperuTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add precios/src/main/java/pe/edu/tecsup/grifo/precios/lista precios/src/test
git commit -m "V2: ms-precios lee la lista de petroperu por posicion"
```

---

### Task 3: Recolector de Petroperú

**Files:**
- Create: `precios/.../fuentes/ClienteFuentes.java` (RestClient con timeout de conexión 5 s y de lectura 20 s;
  User-Agent `grifo-precios/1.0`), `precios/.../fuentes/RecolectorPetroperu.java`
- Create: entidades y repositorios `ListaPetroperu`, `ValorListaEntidad` en `precio/`
- Ya existe (commit del plan): `precios/src/test/resources/fuentes/pagina-listas.html` (la página real del 25/11/26)
- Test: `precios/.../fuentes/RecolectorPetroperuTest.java`

**Interfaces:**
- Consumes: `LectorListaPetroperu.leer` (Tarea 2).
- Produces:
  - `enum Revision { NUEVA, SIN_CAMBIOS, ILEGIBLE, SIN_CONEXION }`
  - `record ResultadoRevision(Revision revision, Long listaId)` (`listaId` solo si `NUEVA`)
  - `ResultadoRevision RecolectorPetroperu.revisar()` — `@Transactional`
  - La URL del PDF más reciente es el **primer** enlace que coincide con
    `/Storage/tbl_listas_de_precio/[^"]+\.pdf` en la página, resuelto contra `https://www.petroperu.com.pe`.

- [ ] **Step 1: Escribir las pruebas que fallan** (servidor falso con `MockRestServiceServer` sobre el
  `RestClient.Builder` de `ClienteFuentes`)

```java
@Test void una_lista_nueva_se_guarda_con_sus_valores() {
    servidor.expect(requestTo(PAGINA)).andRespond(withSuccess(html, TEXT_HTML));
    servidor.expect(requestTo(PDF_1750)).andRespond(withSuccess(pdf84, APPLICATION_PDF));
    var r = recolector.revisar();
    assertThat(r.revision()).isEqualTo(Revision.NUEVA);
    assertThat(listas.findById(r.listaId()).orElseThrow().getNumero()).isEqualTo("COMB-84-2026");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM valor_lista", Integer.class)).isGreaterThan(50);
}
@Test void la_misma_url_no_se_procesa_dos_veces() { /* dos revisar(): la segunda da SIN_CAMBIOS y no descarga el PDF */ }
@Test void un_pdf_ilegible_queda_registrado_y_no_da_valores() { /* PDF "Hola" → ILEGIBLE, lista con estado ILEGIBLE, 0 valores */ }
@Test void sin_conexion_no_lanza() { /* página responde 503 → SIN_CONEXION, nada guardado */ }
@Test void mismo_pdf_con_otra_url_no_duplica() { /* misma huella SHA-256 → SIN_CAMBIOS */ }
```

- [ ] **Step 2: Correr** — Run: `./mvnw -q test -Dtest=RecolectorPetroperuTest` — Expected: FAIL.
- [ ] **Step 3: Implementar `revisar()`**: página → URL → si existe en `lista_petroperu`, `SIN_CAMBIOS`; descarga;
  SHA-256; si existe la huella, `SIN_CAMBIOS`; `leer()`; guarda lista (`LEIDA`, `vigente_desde` = 00:00 de Lima
  de la fecha) y sus valores; `ListaIlegibleException` → guarda la lista como `ILEGIBLE`. Errores de red →
  `SIN_CONEXION` con un `log.warn`.
- [ ] **Step 4: Correr** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "V2: ms-precios detecta y guarda cada lista nueva de petroperu"`

---

### Task 4: Señales: tipo de cambio y Brent

**Files:**
- Create: `precios/.../fuentes/RecolectorSenales.java`, entidad `Senal` y su repositorio
- Ya existen (commit del plan): `precios/src/test/resources/fuentes/{sunat,bcrp,er-api,oilprice}.json` (respuestas reales del 25/11/26)
- Test: `precios/.../fuentes/RecolectorSenalesTest.java`

**Interfaces:**
- Produces: `void RecolectorSenales.tipoDeCambio()` (guarda `TC_COMPRA` y `TC_VENTA` con `fuente` = `SUNAT`,
  `BCRP` o `ER_API`); `void RecolectorSenales.petroleo()` (guarda `BRENT` y, si viene, `WTI`; `fuente` =
  `OILPRICEAPI`). Nunca lanzan: ante fallo, `log.warn` y nada guardado.

- [ ] **Step 1: Pruebas que fallan**

```java
@Test void usa_sunat_si_responde()        { /* sunat.json → TC_VENTA 3.479, fuente SUNAT */ }
@Test void si_sunat_falla_usa_bcrp()      { /* SUNAT 500 → BCRP: toma el último periodo con valores distintos de "n.d." (23.Nov.26: compra 3.44971428571429, venta 3.452) */ }
@Test void si_bcrp_falla_usa_er_api()     { /* SUNAT y BCRP 500 → er-api: TC_VENTA = rates.PEN 3.472691, sin TC_COMPRA */ }
@Test void si_todas_fallan_no_guarda_nada(){ }
@Test void guarda_brent_del_demo()        { /* oilprice.json → BRENT 93.16 con fecha_dato = updated_at */ }
```

- [ ] **Step 2: Correr** — Expected: FAIL.
- [ ] **Step 3: Implementar** con `ClienteFuentes`; parseo con Jackson; `BigDecimal` desde texto.
- [ ] **Step 4: Correr** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "V2: ms-precios recolecta tipo de cambio y brent como senales"`

---

### Task 5: Calculadora y revisor

**Files:**
- Create: `precios/.../calculo/{Calculadora,Revisor,EntradaRevision,Revision,Parametro}.java`
- Test: `precios/.../calculo/CalculadoraTest.java`, `precios/.../calculo/RevisorTest.java`

**Interfaces:**
- Produces:
  - `record Parametro(BigDecimal flete, BigDecimal margen, BigDecimal margenMinimo, BigDecimal redondeo,
    BigDecimal maxCambio, BigDecimal maxCambioDia, BigDecimal maxSaltoLista)` (`maxSaltoLista` en %, p. ej. `12`)
  - `static BigDecimal Calculadora.aGalon(BigDecimal valor, String unidad, BigDecimal kgPorGalon)` (`unidad` `GAL` o `KG`)
  - `static BigDecimal Calculadora.precio(BigDecimal costoPorGalon, Parametro p)` — `costo + flete + margen`
    redondeado **hacia arriba** al múltiplo de `redondeo`, escala 2
  - `record EntradaRevision(BigDecimal costo, BigDecimal precio, BigDecimal vigente, BigDecimal cambiosHoy,
    BigDecimal costoAnterior, Parametro parametro)` — `costo`, `vigente` y `costoAnterior` pueden ser `null`
  - `record Revision(boolean aprobado, String motivo)` (`motivo` null si aprobado)
  - `Revision Revisor.revisar(EntradaRevision e)` — reglas en este orden, la primera que falla da el motivo:
    Dato presente → Piso → Salto de la lista → Cambio por publicación → Cambio en el día. Sin `vigente`, solo
    Dato presente y Piso.

- [ ] **Step 1: Pruebas que fallan**

```java
// Calculadora
assertThat(Calculadora.aGalon(new BigDecimal("2.9500"), "KG", new BigDecimal("2.0400"))).isEqualByComparingTo("6.0180");
assertThat(Calculadora.precio(new BigDecimal("15.6293"), INICIAL)).isEqualByComparingTo("17.33"); // 15.6293+0.20+1.50=17.3293 → 17.33
assertThat(Calculadora.precio(new BigDecimal("15.6293"), INICIAL.conRedondeo("0.10"))).isEqualByComparingTo("17.40");

// Revisor (INICIAL = flete .20, margen 1.50, mínimo .30, redondeo .01, maxCambio 1.00, maxDia 1.50, salto 12)
@Test void aprueba_un_cambio_normal()            { revisar(costo 15.6293, precio 17.33, vigente 17.10, hoy 0, anterior 15.40) → aprobado }
@Test void retiene_sin_dato()                    { costo null → "Dato presente: la lista no trae valor para la planta" }
@Test void retiene_bajo_el_piso()                { costo 15.6293, precio 16.00 → motivo empieza con "Piso" }
@Test void retiene_un_salto_de_lista()           { costo 18.00, precio 19.70, vigente 19.00, anterior 15.40 (16,9 %) → motivo empieza con "Salto de la lista" }
@Test void retiene_un_cambio_grande()            { precio 17.33, vigente 16.20 (1.13) → "Cambio por publicación" }
@Test void retiene_si_el_dia_ya_cambio_mucho()   { precio 17.33, vigente 17.00 (0.33), hoy 1.20 → 1.53 > 1.50 → "Cambio en el día" }
@Test void el_primer_precio_solo_mira_piso_y_dato(){ vigente null, anterior null, precio 17.33 → aprobado }
```

- [ ] **Step 2: Correr** — Expected: FAIL.
- [ ] **Step 3: Implementar** (clases puras, sin Spring). Motivos en español con los números: p. ej.
  `"Cambio por publicación: S/ 1.13 supera el máximo de S/ 1.00"`.
- [ ] **Step 4: Correr** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "V2: ms-precios calcula y revisa cada precio con reglas fijas"`

---

### Task 6: Servicio de precios: calcular, publicar a su hora, manual y forzado

**Files:**
- Create: entidades/repositorios `Sede`, `Producto`, `FuenteProducto`, `ParametroPrecio`, `Calculo`,
  `PrecioPublicado`, `EventoSalida` y `precio/ServicioDePrecios.java`, `fuentes/Programacion.java`
- Test: `precios/.../precio/ServicioDePreciosTest.java`

**Interfaces:**
- Consumes: `RecolectorPetroperu.revisar()` (Tarea 3), `BuscadorDeColumna.valor` (Tarea 2), `Calculadora`,
  `Revisor` (Tarea 5).
- Produces:
  - `void ServicioDePrecios.calcularLista(Long listaId)` — por cada sede activa × producto `AUTOMATICO`: costo
    (columna de `fuente_producto` en la planta de la sede, a galón), precio, revisión; guarda `calculo` como
    `PENDIENTE` (aprobado) o `RETENIDO`, con `vigente_desde` = la de la lista. Idempotente: si ya existe el
    cálculo de esa lista, sede y producto, no hace nada.
  - `int ServicioDePrecios.publicarPendientes(OffsetDateTime ahora)` — publica los `PENDIENTE` con
    `vigente_desde ≤ ahora`: inserta `precio_publicado` (`version = nextval('version_precios')`, origen
    `AUTOMATICO`), marca el cálculo `PUBLICADO` e inserta `evento_salida` (`tipo` `PRECIO_PUBLICADO`, `datos` =
    `{sede, producto, precio, version, vigenteDesde, origen}`), todo en una transacción. Devuelve cuántos.
  - `PrecioPublicado ServicioDePrecios.publicarManual(String sede, String producto, BigDecimal precio, Integer usuarioId)`
  - `PrecioPublicado ServicioDePrecios.forzar(Long calculoId, String motivo, Integer usuarioId)` — solo `RETENIDO`
  - `void ServicioDePrecios.recalcular(String sede, String producto)` — tras cambiar un parámetro: nuevo cálculo
    con la última lista `LEIDA` y `vigente_desde = ahora`
  - `Optional<PrecioPublicado> ServicioDePrecios.vigente(String sede, String producto, OffsetDateTime ahora)`
  - `Programacion`: `@Scheduled` solo si `grifo.precios.programacion.activa=true`: cada 30 min `revisar()` y,
    si `NUEVA`, `calcularLista`; cada 30 s `publicarPendientes(ahora)`; cada 2 h `tipoDeCambio()`; cada 30 min
    `petroleo()`.

- [ ] **Step 1: Pruebas que fallan** (con la lista COMB-84 cargada por el recolector de la Tarea 3 y la base temporal)

```java
@Test void calcula_cada_sede_y_producto_automatico() { /* 2 sedes × 4 automáticos = 8 cálculos PENDIENTE; E01 002 precio 17.33 */ }
@Test void no_publica_antes_de_la_vigencia() {
    // lista vigente desde 25/11/26 00:00 Lima
    assertThat(servicio.publicarPendientes(OffsetDateTime.parse("2026-11-24T23:59:00-05:00"))).isZero();
    assertThat(servicio.publicarPendientes(OffsetDateTime.parse("2026-11-25T00:00:00-05:00"))).isEqualTo(8);
}
@Test void publicar_dos_veces_no_duplica_versiones() { /* segunda llamada → 0; 8 versiones distintas y correlativas */ }
@Test void calcular_la_misma_lista_dos_veces_no_duplica() { }
@Test void cada_publicacion_deja_su_evento_de_salida() { /* 8 eventos sin enviado_en, datos.sede/producto/precio/version */ }
@Test void un_retenido_no_se_publica_y_se_puede_forzar() { /* vigente previo 15.00 → 17.33 es cambio > 1.00 → RETENIDO; forzar → origen FORZADO */ }
@Test void el_gnv_es_manual() { /* publicarManual("E01","004",2.10,…) → versión nueva, origen MANUAL; calcularLista no crea cálculo de 004 */ }
@Test void una_columna_ausente_retiene_con_motivo() { /* fuente_producto de 005 apunta a "DIESEL INEXISTENTE" → RETENIDO "Dato presente…" */ }
```

- [ ] **Step 2: Correr** — Expected: FAIL.
- [ ] **Step 3: Implementar.** `cambiosHoy` = suma de |precio − anterior| de las publicaciones de esa sede y producto
  con `vigente_desde` en el día de Lima de la nueva vigencia; `costoAnterior` = costo del cálculo de la lista
  `LEIDA` previa para esa sede y producto. Bloquear la fila de la sede (`SELECT … FOR UPDATE`) al calcular y
  publicar, para que dos réplicas no se pisen.
- [ ] **Step 4: Correr** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "V2: ms-precios publica cada precio a su hora con version y evento"`

---

### Task 7: Seguridad y API REST de ms-precios

**Files:**
- Create: `precios/.../comun/{SeguridadConfig,FiltroDeServicio,ErroresHttp}.java`,
  `precios/.../web/{PreciosController,CalculosController,ParametrosController,SedesController,FuentesController}.java`
  y sus DTO (`record`)
- Test: `precios/.../web/*ControllerTest.java`, `precios/.../comun/SeguridadTest.java`

**Interfaces:**
- Consumes: `ServicioDePrecios` (Tarea 6), `RecolectorPetroperu` (Tarea 3).
- Produces (rutas y roles de la spec, sección 6):
  - `record PrecioVigente(String sede, String producto, BigDecimal precio, long version, OffsetDateTime vigenteDesde, String origen)`
  - `record PreciosVigentes(long version, List<PrecioVigente> precios)` — `version` = la mayor publicada
  - `GET /api/v1/precios/vigentes?desdeVersion=N` con `X-Grifo-Servicio` → `PreciosVigentes`
  - Usuarios: JWT RS256 verificado con `spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${GRIFO_JWKS_URL}`,
    issuer `grifo-api`, rol en la claim `rol` → autoridad `ROLE_<rol>`. Escritura solo `DUENO`; lectura
    `DUENO` y `ADMIN`.

- [ ] **Step 1: Pruebas que fallan** (tokens firmados en la prueba con una llave RSA propia y un `JwtDecoder` de
  prueba con su llave pública)

```java
@Test void el_servicio_lee_vigentes_desde_una_version() { /* X-Grifo-Servicio correcta, desdeVersion=3 → solo versiones > 3 */ }
@Test void sin_clave_de_servicio_ni_token_es_401() { }
@Test void clave_de_servicio_incorrecta_es_401() { }
@Test void el_admin_lee_pero_no_cambia_parametros() { /* GET 200; PUT /parametros/E01/002 → 403 */ }
@Test void el_dueno_cambia_el_margen_y_se_recalcula() { /* PUT margen 1.80 → nuevo cálculo de E01 002 = 17.63 */ }
@Test void el_dueno_fuerza_un_retenido_con_motivo() { /* sin motivo → 400; con motivo → 200 origen FORZADO */ }
@Test void el_dueno_publica_el_gnv() { /* POST /precios/manual {sede E01, producto 004, precio 2.10} → 201 */ }
@Test void fuentes_muestra_la_ultima_lista_y_senales() { /* numero COMB-84-2026, TC_VENTA */ }
@Test void un_precio_negativo_es_400_en_rfc9457() { /* content-type application/problem+json */ }
```

- [ ] **Step 2: Correr** — Expected: FAIL.
- [ ] **Step 3: Implementar.** `FiltroDeServicio` autentica la petición como servicio (`ROLE_SERVICIO`) solo si la
  cabecera coincide; si viene y no coincide, 401 sin seguir. Validación con Bean Validation: precio, flete y
  margen ≥ 0 y ≤ 100; motivo de forzado 5 a 200 caracteres.
- [ ] **Step 4: Correr** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "V2: api rest de ms-precios con tokens de la api y clave de servicio"`

---

### Task 8: Notificador (bandeja de salida → API)

**Files:**
- Create: `precios/.../salida/Notificador.java`
- Test: `precios/.../salida/NotificadorTest.java`

**Interfaces:**
- Consumes: `evento_salida` (Tarea 6).
- Produces: `int Notificador.enviarPendientes()` — por cada evento sin `enviado_en` con `proximo_intento ≤ ahora`
  (agregar la columna `proximo_intento timestamptz` en una migración `V2__reintentos_de_salida.sql`), envía
  `POST ${GRIFO_API_URL}/api/v1/interno/precios/aviso` con `X-Grifo-Servicio` y cuerpo `{"version": N}`. 2xx →
  `enviado_en = ahora`. Error → `intentos + 1`, `proximo_intento = ahora + min(2^intentos, 300) s`. Un solo aviso
  por tanda con la mayor versión pendiente basta (la API pide todo lo nuevo); se marcan todos los de la tanda.
  `Programacion` lo llama cada 5 s.

- [ ] **Step 1: Pruebas que fallan**

```java
@Test void envia_un_aviso_con_la_mayor_version_y_marca_todos() { /* 3 eventos (v 7,8,9) → un POST {"version":9}; 3 enviados */ }
@Test void si_la_api_falla_reintenta_con_espera() { /* 503 → intentos 1, proximo_intento ≈ ahora+2 s; segunda llamada antes de eso no envía */ }
@Test void sin_eventos_no_llama() { }
```

- [ ] **Step 2: Correr** — Expected: FAIL. **Step 3: Implementar.** **Step 4: Correr** — Expected: PASS.
- [ ] **Step 5: Commit** — `git commit -m "V2: ms-precios avisa a la api desde su bandeja de salida"`

---

### Task 9: API — precio por estación (V29)

**Files:**
- Create: `datos/migraciones/V29__precio_por_sede.sql`
- Modify: `api/.../producto/PrecioProducto.java` (campos `estacionId` Short, `versionPrecios` Long),
  `api/.../producto/PrecioProductoRepository.java`, `api/.../venta/VentaService.java:341` (precio vigente),
  `api/.../playa/PanelTerminalService.java:84` (precios de la terminal)
- Modify: `api/src/test/java/pe/edu/tecsup/grifo/GrifoApiApplicationTests.java` (cantidad de tablas: +1)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/producto/PrecioPorEstacionTest.java`

**Interfaces:**
- Produces:
  - SQL: `ALTER TABLE precio_producto ADD COLUMN estacion_id smallint REFERENCES estacion(id), ADD COLUMN
    version_precios bigint;` `DROP INDEX ux_precio_vigente; CREATE UNIQUE INDEX ux_precio_vigente ON
    precio_producto (producto_id, coalesce(estacion_id, 0)) WHERE vigente_hasta IS NULL;` tabla
    `sincronizacion_precios (id smallint PRIMARY KEY CHECK (id = 1), version bigint NOT NULL DEFAULT 0,
    actualizado_en timestamptz)` con la fila 1; usuario técnico `servicio.precios` (rol `REPORTES`, `activo =
    false`, `password_hash = '!'`: no es un hash BCrypt, así que ninguna clave coincide).
  - `Optional<PrecioProducto> PrecioProductoRepository.buscarVigenteEn(Integer productoId, Short estacionId, OffsetDateTime instante)`
    — el de la estación si existe; si no, el de toda la empresa (`estacion_id IS NULL`).
  - `List<PrecioProducto> PrecioProductoRepository.vigentesDeEstacion(Collection<Integer> productoIds, Short estacionId)`
    — misma regla, uno por producto.
  - La firma anterior `buscarVigenteEn(Integer, OffsetDateTime)` se elimina; sus usos pasan la estación de la
    terminal (`terminal.getEstacion().getId()`).

- [ ] **Step 1: Pruebas que fallan**

```java
@Test void una_venta_usa_el_precio_de_la_estacion_de_su_terminal() { /* empresa 20.90, E02 21.50 → venta en terminal de E02 cobra 21.50 */ }
@Test void sin_precio_de_estacion_usa_el_de_la_empresa() { /* solo empresa 20.90 → 20.90 */ }
@Test void la_cotizacion_y_la_venta_coinciden() { }
@Test void la_terminal_ve_los_precios_de_su_estacion() { }
@Test void puede_haber_un_vigente_por_estacion_y_uno_de_empresa() { /* el índice único no lo impide */ }
```

- [ ] **Step 2: Correr** — Run: `cd api && ./mvnw -q test -Dtest=PrecioPorEstacionTest` — Expected: FAIL.
- [ ] **Step 3: Implementar** la migración y los cambios de repositorio y servicios.
- [ ] **Step 4: Correr toda la suite de la API** — Run: `cd api && ./mvnw -q verify` — Expected: todas pasan.
- [ ] **Step 5: Commit** — `git commit -m "V2: la api cobra el precio de la estacion de cada terminal (v29)"`

---

### Task 10: API — sincronizador, aviso interno y bloqueo del cambio manual

**Files:**
- Create: `api/.../producto/ClientePrecios.java` (RestClient; timeouts 2 s conexión, 5 s lectura),
  `api/.../producto/SincronizadorDePrecios.java`, `api/.../producto/AvisoDePreciosController.java`
- Modify: `api/.../aviso/EventosDeOperacion.java:32` (`PrecioCambiado(Integer productoId, BigDecimal precio,
  Short estacionId)`, `estacionId` null = todas), `api/.../aviso/AvisosEnVivo.java:187-191` (con estación: a los
  administradores y solo a las terminales de esa estación), `api/.../producto/ProductoService.java:139`
  (`cambiarPrecio` → 409 si `GRIFO_PRECIOS_URL` está definida), `api/.../comun/SeguridadConfig.java`
  (`/api/v1/interno/**` sin token, protegido por la clave de servicio), `api/src/main/resources/application.properties`
  (`grifo.precios.url=${GRIFO_PRECIOS_URL:}`, `grifo.precios.clave-servicio=${GRIFO_PRECIOS_CLAVE_SERVICIO:}`)
- Test: `api/.../producto/SincronizadorDePreciosTest.java`, `api/.../producto/AvisoDePreciosControllerTest.java`

**Interfaces:**
- Consumes: `GET /api/v1/precios/vigentes?desdeVersion=N` → `PreciosVigentes` (Tarea 7); `POST
  /api/v1/interno/precios/aviso` (Tarea 8); `PrecioProductoRepository` (Tarea 9).
- Produces: `int SincronizadorDePrecios.sincronizar()` — `@Scheduled(fixedDelay = 30 s)` si la URL está definida y
  llamado al recibir el aviso (asíncrono: el aviso responde 202 sin esperar). Por cada precio en orden de versión:
  estación por `codigo` y producto por `codigo`; si alguno no existe, `log.warn` y se salta; cierra el vigente
  de esa estación y producto, inserta el nuevo (`registrado_por` = `servicio.precios`, `version_precios`),
  publica `PrecioCambiado(producto, precio, estacion)`, y al final guarda la mayor versión en
  `sincronizacion_precios`. Un precio con `vigenteDesde` futura no llega (ms-precios solo entrega vigentes).
  Cualquier error de red: `log.warn`, devuelve 0, no lanza.

- [ ] **Step 1: Pruebas que fallan** (`MockRestServiceServer` sobre `ClientePrecios`)

```java
@Test void aplica_los_precios_nuevos_y_guarda_la_version() { /* v 10 y 11 para E01 002 → vigente 17.33, version 11 */ }
@Test void pide_solo_lo_nuevo() { /* version guardada 11 → pide desdeVersion=11 */ }
@Test void una_sede_o_producto_desconocido_se_salta() { /* E99 → se ignora, el resto se aplica */ }
@Test void si_ms_precios_no_responde_no_lanza_y_se_sigue_vendiendo() { /* 503 / timeout → 0; una venta posterior cobra el precio anterior */ }
@Test void el_aviso_exige_la_clave_de_servicio() { /* sin cabecera → 401; con clave → 202 */ }
@Test void con_ms_precios_activo_el_cambio_manual_es_409() { /* PUT /productos/{id}/precio → 409 "Los precios los publica ms-precios" */ }
@Test void el_aviso_en_vivo_llega_solo_a_las_terminales_de_esa_estacion() { }
```

- [ ] **Step 2: Correr** — Expected: FAIL. **Step 3: Implementar.**
- [ ] **Step 4: Correr toda la suite** — Run: `cd api && ./mvnw -q verify` — Expected: todas pasan.
- [ ] **Step 5: Commit** — `git commit -m "V2: la api sincroniza los precios de ms-precios por estacion"`

---

### Task 11: Documentación y semilla

**Files:**
- Create: `precios/README.md` (qué hace, variables, cómo probar, fuentes y su frecuencia),
  `precios/AGENTS.md` (reglas: único escritor de precios, nunca en la ruta de una venta, pruebas sin internet)
- Modify: `AGENTS.md` (tabla de carpetas: `precios/`; regla 2: «`ms-precios` escribe solo en su base
  `grifo_precios`»), `docs/arquitectura.md` (diagrama con `ms-precios`), `docs/v2/backend.md` (sección nueva
  4.17 «Precios: ms-precios»), `api/.env.example` (`GRIFO_PRECIOS_URL`, `GRIFO_PRECIOS_CLAVE_SERVICIO`)
- Create: `datos/semillas/precios_iniciales.py` (biblioteca estándar; con token de DUENO revisa la lista, muestra
  los cálculos y precios vigentes; `--publicar-gnv 2.10` publica el GNV de cada sede)

- [ ] **Step 1:** Escribir los documentos. **Step 2:** `python3 -m py_compile datos/semillas/precios_iniciales.py`
  — Expected: sin salida.
- [ ] **Step 3: Commit** — `git commit -m "V2: documentacion de ms-precios y semilla de precios"`

---

### Task 12: Despliegue en la demo (fuera del repo, `/proyectos/despliegue`)

No se commitea al repo. Cada paso con su verificación.

- [ ] **Step 1:** `precios/Dockerfile` en la demo (igual al de la API: `eclipse-temurin:25-jdk` →
  `eclipse-temurin:25-jre`, usuario sin privilegios, `HEALTHCHECK` a `/actuator/health/readiness` en 8082).
- [ ] **Step 2:** `scripts/base-precios.sh`: crea la base `grifo_precios` y el usuario `grifo_precios_app` con
  contraseña de `.env` (`GRIFO_PRECIOS_DB_PASSWORD`); `generar-env.sh` agrega esa clave y
  `GRIFO_PRECIOS_CLAVE_SERVICIO`.
- [ ] **Step 3:** `compose.yml`: servicio `precios` (redes `datos`, `interna`, `salida`; `read_only`,
  `cap_drop: [ALL]`; `GRIFO_JWKS_URL=http://api:8081/api/v1/auth/jwks`, `GRIFO_API_URL=http://api:8081`,
  `grifo.precios.programacion.activa=true`); la API recibe `GRIFO_PRECIOS_URL=http://precios:8082` y la clave.
- [ ] **Step 4:** `nginx.conf`: `location /api/v1/interno/ { return 404; }`; recargar nginx.
- [ ] **Step 5:** `autodesplegar.sh`: `precios` en construir, respaldar y volver atrás; `sano()` espera también a
  `grifo_demo_precios`.
- [ ] **Step 6: Verificar**
  Run: `curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8088/api/v1/interno/precios/aviso` →
  Expected: `404`.
  Run: `docker exec grifo_demo_db psql -U grifo -d grifo_precios -Atc "select numero, estado from lista_petroperu"`
  → Expected: la lista vigente de Petroperú `LEIDA`.
  Run: `docker exec grifo_demo_db psql -U grifo -d grifo_v2 -Atc "select count(*) from precio_producto where
  estacion_id is not null and vigente_hasta is null"` → Expected: `4` por cada estación que exista en la API
  (E02 existe recién cuando se cargue el banco completo; mientras no, el sincronizador la salta con un aviso), y la
  terminal muestra el precio nuevo en vivo.
