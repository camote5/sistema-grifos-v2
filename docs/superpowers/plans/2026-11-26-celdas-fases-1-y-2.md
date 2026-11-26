# Celdas por sede, fases 1 y 2 — Plan de implementación

**Fecha:** 26/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que la API pueda correr como **celda de una sola sede** y que la demo quede desplegada como dos
celdas (E01 y E02) y un centro con `ms-precios`, cada sede con su administrador, sus datos y sus solicitudes.

**Arquitectura:** la celda es la API de hoy con `GRIFO_SEDE_CODIGO` definido: una sola estación (adoptada al
arrancar en una base nueva), su serie de comprobantes fijada por configuración, sin alta de más estaciones, y
precios pedidos solo para su sede. `ms-precios` avisa a varias celdas. Las cookies llevan un sufijo opcional para
que dos celdas bajo el mismo nombre de host no se pisen la sesión.

**Stack:** Spring Boot 4.2 / Java 25, PostgreSQL 17 + Flyway, Python 3 (semillas), Docker Compose (demo).

**Spec:** [`docs/superpowers/specs/2026-11-26-reestructuracion-en-celdas-design.md`](../specs/2026-11-26-reestructuracion-en-celdas-design.md)

## Global Constraints (Restricciones globales)

- Sin `GRIFO_SEDE_CODIGO` la API se comporta **exactamente como hoy** (varias estaciones, sin sufijos): todas las
  pruebas existentes siguen pasando sin tocarlas.
- Variables nuevas de la API (todas opcionales): `GRIFO_SEDE_CODIGO`, `GRIFO_SEDE_NOMBRE`, `GRIFO_SEDE_DIRECCION`,
  `GRIFO_SEDE_ANEXO` (4 dígitos), `GRIFO_SEDE_SERIE` (1–99), `GRIFO_COOKIES_SUFIJO`. Propiedades: `grifo.sede.codigo`,
  `.nombre`, `.direccion`, `.anexo`, `.serie`; `grifo.cookies.sufijo`.
- Series de la sede n: `F00n`, `B00n`, `FC0n`, `BC0n` (mismo formato que `EstacionService.crearSeries`).
- **Nunca** se renumera una serie que ya emitió comprobantes ni se cambia el código de una estación con ventas: en
  ese caso la API **no arranca** y dice por qué.
- Mensaje exacto al crear una estación en modo celda (409): «Esta instalación es de una sola sede (<código>): no
  admite más estaciones».
- `ms-precios`: `GRIFO_API_URL` admite varias URL separadas por coma; la clave de servicio sigue siendo una (las
  claves por celda llegan con `ms-central`, fase 3).
- Migraciones: esta entrega **no** agrega migraciones. Sin credenciales en el código. Identificadores en español sin
  tildes. Commits `V2: …` con `Co-Authored-By`. Rama y PR hacia `develop`.
- Pruebas contra bases temporales vacías (puerto 5434), nunca la de desarrollo.

## Review Focus (Foco de revisión)

1. **Activar el modo celda sobre una base con dos estaciones o con ventas bajo otro código** → no arranca y explica
   qué retirar; no toca ningún dato. (Tarea 1.)
2. **Reiniciar una celda ya adoptada** (misma configuración, con ventas y comprobantes) → arranca sin cambiar nada.
   (Tarea 1.)
3. **Sufijo de cookies vacío** → nombres idénticos a los de hoy; con sufijo, una cookie sin sufijo (de otra celda) se
   ignora. (Tarea 2.)
4. **Una celda apagada** no impide que `ms-precios` avise a las demás ni que publique. (Tarea 4.)
5. **`ms-precios` responde precios de otra sede** (versión anterior sin filtro) → la celda los ignora sin error.
   (Tarea 3.)

---

### Task 1: Modo celda en la API

**Files:**
- Create: `api/.../estacion/ModoCelda.java` (componente con la configuración), `api/.../estacion/InicializadorDeCelda.java`
- Modify: `api/.../estacion/EstacionService.java` (`crear`), `api/src/main/resources/application.properties`, `api/.env.example`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/estacion/ModoCeldaTest.java`

**Interfaces:**
- Produces:
  - `ModoCelda`: `boolean activo()` (hay código), `String codigo()` (en mayúsculas), `Optional<String> nombre()`,
    `direccion()`, `anexo()`, `OptionalInt serie()`.
  - `InicializadorDeCelda.adoptar()` (lo llama un `ApplicationRunner` con `@Order` posterior a Flyway; público para
    probarlo): no hace nada si el modo no está activo.
    - Más de una estación → `IllegalStateException` «Esta base tiene N estaciones (…códigos…): una celda admite una
      sola. Retira las demás antes de definir GRIFO_SEDE_CODIGO».
    - Una estación con otro código: si no hay ventas ni comprobantes, pasa a llamarse como la sede (código y, si
      vienen, nombre, dirección y anexo); si los hay → `IllegalStateException` «La estación <actual> ya tiene
      movimientos: no puede pasar a ser <código>».
    - Serie configurada distinta de la que tiene la estación: si ninguna de sus series emitió (`ultimo_numero = 0` y
      ningún comprobante la usa), se reemplazan por las de `n`; si alguna emitió → `IllegalStateException` «La
      serie <actual> ya emitió comprobantes: no se puede cambiar a <nueva>».
    - Todo en una transacción: o adopta completo o no cambia nada.

- [ ] **Step 1: Pruebas que fallan** (`@SpringBootTest @Transactional`; el inicializador se llama a mano con un
  `ModoCelda` armado en la prueba)

```java
@Test void sin_codigo_no_hace_nada_y_se_pueden_crear_estaciones()      // POST /estaciones → 201 como hoy
@Test void adopta_la_estacion_unica_de_una_base_nueva()                // E01 → E02 «Sede Norte», anexo 0001
@Test void asigna_las_series_de_su_numero_si_aun_no_emitio()           // serie 2 → F002, B002, FC02, BC02
@Test void con_la_misma_configuracion_no_cambia_nada()                 // segunda llamada: mismas filas
@Test void no_arranca_si_hay_mas_de_una_estacion()                     // mensaje con los códigos
@Test void no_cambia_el_codigo_de_una_estacion_con_ventas()            // IllegalStateException; código intacto
@Test void no_cambia_una_serie_que_ya_emitio()                         // ultimo_numero = 5 → excepción; serie intacta
@Test void una_estacion_con_ventas_y_su_mismo_codigo_arranca_igual()   // sin excepción
@Test void en_modo_celda_no_se_crean_mas_estaciones()                  // POST /estaciones → 409 con el mensaje exacto
@Test void el_codigo_se_normaliza_a_mayusculas()                       // «e02» → E02
```

- [ ] **Step 2: Correr** — `cd api && GRIFO_DB_URL=jdbc:postgresql://localhost:5434/grifo_v2 ./mvnw -q -B test -Dtest=ModoCeldaTest` — Expected: FAIL.
- [ ] **Step 3: Implementar.**
- [ ] **Step 4: Suite completa** — `./mvnw -q -B verify` — Expected: todas pasan.
- [ ] **Step 5: Commit** — `V2: la api puede correr como celda de una sola sede`

---

### Task 2: Sufijo de cookies por celda

**Files:**
- Modify: `api/.../auth/CookiesDeSesion.java`, `api/.../auth/AuthController.java`, `api/.../terminal/ActivacionController.java`, `application.properties`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/auth/SufijoDeCookiesTest.java`

**Interfaces:**
- Produces: `grifo.cookies.sufijo=${GRIFO_COOKIES_SUFIJO:}`. Las cuatro cookies (`grifo_renovacion`,
  `grifo_renovacion_terminal`, `grifo_activacion`, `grifo_terminal`) se emiten, se leen y se borran con el nombre base
  más el sufijo. `CookiesDeSesion.nombre(String base)` devuelve el nombre real; `nombreDeRenovacion(canal)` pasa a ser
  de instancia. En `@CookieValue`, el nombre usa el marcador `${grifo.cookies.sufijo:}` (Spring lo resuelve).

- [ ] **Step 1: Pruebas que fallan** (`@SpringBootTest(properties = "grifo.cookies.sufijo=_e02")`, MockMvc)

```java
@Test void el_ingreso_emite_la_cookie_de_renovacion_con_sufijo()      // Set-Cookie: grifo_renovacion_e02=…
@Test void renovar_lee_la_cookie_con_sufijo()                          // con grifo_renovacion_e02 → 200
@Test void una_cookie_sin_sufijo_se_ignora()                           // con grifo_renovacion (otra celda) → 401
@Test void la_cookie_de_terminal_y_la_de_activacion_llevan_sufijo()    // grifo_terminal_e02, grifo_activacion_e02
@Test void salir_borra_la_cookie_con_sufijo()                          // Max-Age=0 en grifo_renovacion_e02
```

- [ ] **Step 2: Correr** — Expected: FAIL. **Step 3: Implementar.**
- [ ] **Step 4: Suite completa** — Expected: todas pasan (sin sufijo, los nombres no cambian).
- [ ] **Step 5: Commit** — `V2: las cookies de sesion admiten un sufijo por celda`

---

### Task 3: La celda pide solo los precios de su sede

**Files:**
- Modify: `api/.../producto/ClientePrecios.java` (recibe `ModoCelda`)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/producto/PreciosDeLaCeldaTest.java`

**Interfaces:**
- Consumes: `ModoCelda.activo()`, `codigo()` (Tarea 1).
- Produces: en modo celda la consulta es `GET /api/v1/precios/vigentes?desdeVersion=N&sede=<código>`; sin modo celda,
  como hoy.

- [ ] **Step 1: Pruebas que fallan** (`MockRestServiceServer`)

```java
@Test void en_modo_celda_pide_los_precios_de_su_sede()        // la URL lleva &sede=E02
@Test void sin_modo_celda_pide_como_antes()                   // sin sede
@Test void ignora_un_precio_de_otra_sede_que_llegue_igual()   // respuesta con E01 y E02 → solo aplica E02, sin excepción
```

- [ ] **Step 2–4:** correr (FAIL), implementar, suite completa.
- [ ] **Step 5: Commit** — `V2: la celda pide a ms-precios solo los precios de su sede`

---

### Task 4: ms-precios avisa a varias celdas

**Files:**
- Modify: `precios/.../salida/Notificador.java`, `precios/README.md`, `precios/.env.example`
- Test: `precios/src/test/java/pe/edu/tecsup/grifo/precios/salida/NotificadorTest.java` (se amplía)

**Interfaces:**
- Produces: `grifo.api.url` admite varias URL separadas por coma (espacios ignorados). `enviarPendientes()` avisa a
  **todas**; marca la tanda como enviada solo si todas respondieron; si alguna falla, registra el fallo (reintento con
  la espera de siempre) pero las demás ya recibieron el aviso. Una sola URL: como hoy.

- [ ] **Step 1: Pruebas que fallan**

```java
@Test void avisa_a_cada_celda()                                  // dos URL → dos POST con la misma versión
@Test void si_una_celda_falla_las_demas_reciben_el_aviso()       // E01 503, E02 200 → E02 recibió; tanda sigue pendiente
@Test void acepta_espacios_y_barras_finales()                    // "http://a/ , http://b" → dos destinos bien formados
```

- [ ] **Step 2–4:** correr (FAIL), implementar, `cd precios && GRIFO_PRECIOS_DB_URL=jdbc:postgresql://localhost:5434/grifo_precios_pruebas ./mvnw -q -B verify`.
- [ ] **Step 5: Commit** — `V2: ms-precios avisa a todas las celdas`

---

### Task 5: Banco de datos de una celda y documentación

**Files:**
- Create: `datos/semillas/banco_de_celda.py` (parte de `banco_completo.py` de la rama `datos/v2-banco-completo-y-sede-2`,
  adaptado: trabaja sobre la única estación de la celda, crea combustibles por clave del catálogo y elige el plan y el
  personal con `--sede`)
- Modify: `datos/semillas/README.md`, `docs/v2/backend.md` (sección 4.19 «Celdas por sede»), `AGENTS.md` (regla 2 y
  tabla), `api/README.md` (variables)

**Interfaces:**
- Produces: `python3 datos/semillas/banco_de_celda.py --api URL --usuario ADMIN --sede E02 [--ventas N]`.
  Requiere haber corrido antes `banco_de_pruebas.py --estacion <sede>` (catálogo base e isla de pruebas). La última
  isla queda para pruebas; el personal y el plan de islas salen de tablas por sede (`E01`, `E02`).

- [ ] **Step 1:** Escribir el script y correrlo dos veces contra una API temporal en modo celda (`GRIFO_SEDE_CODIGO=E02`,
  `GRIFO_SEDE_SERIE=2`, base vacía en 5434) después de `banco_de_pruebas.py --estacion E02`. Expected: ambas terminan
  con 0; una sola estación `E02`; series `F002…`; ventas solo en islas normales; ningún combustible sin clave.
- [ ] **Step 2:** Documentación.
- [ ] **Step 3: Commit** — `V2: banco de datos de una celda y documentacion del modo celda`

---

### Task 6: La demo como dos celdas y un centro (fuera del repo, `/proyectos/despliegue`)

No va al repositorio. Cada paso con respaldo previo y su verificación; si algo falla, se vuelve atrás con
`estado/respaldo-config-2026-11-26/` y el respaldo de la base.

- [ ] **Step 1:** Respaldo de las tres bases y de toda la configuración.
- [ ] **Step 2: Centro.** Proyecto Compose `grifo-centro` con su PostgreSQL y `ms-precios`; se traslada la base
  `grifo_precios` (volcado y restauración); red `grifo-enlace` compartida con las celdas.
  Verificar: mismos 14 precios publicados y misma versión máxima que antes.
- [ ] **Step 3: Celda E01.** En su base se retira la estación E02 con un script probado antes sobre una copia
  (ventas, cajas, comprobantes, terminales, islas, tanques, series, personal y la cuenta `testmanuel2` de E02).
  Luego `GRIFO_SEDE_CODIGO=E01`, `GRIFO_SEDE_SERIE=1`, `GRIFO_COOKIES_SUFIJO=_e01`.
  Verificar: arranca; una estación; las ventas de E01 intactas (281); precios por estación intactos.
- [ ] **Step 4: Celda E02.** Proyecto `grifo-e02`: base nueva, API con `GRIFO_SEDE_CODIGO=E02`, `GRIFO_SEDE_SERIE=2`,
  `GRIFO_COOKIES_SUFIJO=_e02`, administrador `testmanuel2`; gateway en `127.0.0.1:8089`; analítica e IA propias.
  Banco: `banco_de_pruebas.py --estacion E02` y `banco_de_celda.py --sede E02`.
- [ ] **Step 5:** `ms-precios` avisa a las dos celdas; cada celda recibe solo sus precios.
- [ ] **Step 6:** Enlace público de E02 (Funnel :8443 → 8089). Si pide privilegios, lo ejecuta el usuario.
- [ ] **Step 7:** `autodesplegar.sh` y `respaldo.sh` para tres proyectos (construir una vez, levantar los tres,
  comprobar las dos celdas y el centro, volver atrás).
- [ ] **Step 8: Verificación final**
  - Una solicitud de activación hecha en el enlace de E02 aparece solo en la base de E02.
  - `testmanuel` no entra en E02 y `testmanuel2` no entra en E01.
  - Con `ms-precios` detenido, las dos celdas siguen cotizando; con la celda E02 detenida, E01 sigue vendiendo.
  - Lo que no se pudo probar queda en `/proyectos/despliegue/estado/pruebas-pendientes-celdas-2026-11-26.md`.
