# Crédito al contado y los 13 pendientes — plan de implementación

**Fecha:** 07/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que una empresa con línea que paga al contado venda como cualquier cliente, que el crédito no se mezcle con otros medios, y cerrar los 13 errores menores de la línea de crédito.

**Arquitectura:** la regla vive en `VentaService` (API); la terminal (`terminal.js`) solo la refleja. Los arreglos tocan `credito/` en la API, una migración V21 (índice e idempotencia de pagos) y el panel `web/configuracion`.

**Stack:** Spring Boot 4.1 (Java 21), PostgreSQL 17 con Flyway, Django (panel), JavaScript sin framework (terminal).

**Spec:** `docs/superpowers/specs/2026-11-07-credito-contado-y-pendientes-design.md` · pendientes: `docs/reportes/2026-11-06-pendientes-lineas-de-credito.md`

## Global Constraints (Restricciones globales)

- Lógica de negocio solo en `api/`; el panel y la terminal solo reflejan la regla.
- Las migraciones aplicadas no se tocan: todo lo de datos va en **V21**.
- Pruebas de la API contra la base temporal `grifo_v2_pruebas`, nunca contra la de desarrollo (`grifo2_db`, puerto 5433, tiene datos de camote5).
- Montos con `BigDecimal` y escala 2; nada de `double`.
- Mensajes al usuario en español, sin cambiar los que ya prueban otras pruebas salvo los que este plan nombra.
- Commits con el estilo `V2: <qué cambia>` y la línea `Co-Authored-By` de la sesión.
- Nada de merge ni push a `develop` o `main`.

## Review Focus (Foco de revisión)

1. Venta al contado con el RUC de una empresa con línea **deshabilitada y sin placas** → se emite (201) sin placa ni km. Prueba en la Tarea 1.
2. Pago del panel enviado dos veces con el mismo `uuid` → un solo pago y la misma respuesta; un pago **sin** `uuid` (otros clientes de la API) sigue funcionando. Pruebas en la Tarea 6.
3. Anular una venta de antes de V19 cuando el saldo inicial ya está **pagado en parte** → baja solo lo pendiente del saldo inicial y el resto va a devolución. Prueba en la Tarea 3.
4. `?mes=2026-13` o `?mes=abc` en el panel → mensaje y la página del mes actual, nunca 500. Prueba en la Tarea 7.
5. Venta con `CREDITO` por el total y un segundo pago de 0.00 en efectivo → se rechaza igual que una mezcla. Prueba en la Tarea 1.

---

### Task 1 (Tarea 1): Contado = venta normal, crédito sin mezcla, aviso sin «null»

Pendientes R1, R2 y #3.

**Files:**
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/venta/VentaService.java` (bloque 2 y 2b, `validarPagos`)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/VentaACreditoTest.java`

**Interfaces:**
- Produces: mensajes nuevos que la Tarea 8 no repite pero la terminal muestra tal cual:
  - `"Una venta a crédito se paga entera a crédito"`
  - `"La placa y el kilometraje solo van con una venta a crédito"`

- [ ] **Step 1: Escribir las pruebas que fallan**

Reemplazar `conElRucDeUnaEmpresaConLineaLaPlacaEsObligatoriaAlContado` y ajustar `sinEmpresaConLineaNoSeIndicaPlaca`:

```java
@Test
void alContadoUnaEmpresaConLineaVendeSinPlaca() throws Exception {
    jdbc.update("UPDATE cliente SET estado_linea = 'DESHABILITADA', estado_motivo = 'Contrato terminado', "
            + "saldo_pendiente = 900 WHERE id = ?", cliente);
    jdbc.update("UPDATE unidad_cliente SET activa = false WHERE cliente_id = ?", cliente);
    vender(VentaJson.factura(RUC, RAZON).importe(e.manguera, "50.00").pago("EFECTIVO", "50.00"))
            .andExpect(status().isCreated());
    assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class, cliente))
            .isEqualByComparingTo("900.00");
}

@Test
void alContadoNoSeIndicaPlaca() throws Exception {
    vender(VentaJson.factura(RUC, RAZON).importe(e.manguera, "50.00").pago("EFECTIVO", "50.00").unidad(unidad, 2000))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.detail").value("La placa y el kilometraje solo van con una venta a crédito"));
}

@Test
void creditoMezcladoConOtroMedioSeRechaza() throws Exception {
    vender(VentaJson.factura(RUC, RAZON).importe(e.manguera, "50.00").pago("CREDITO", "30.00")
            .pago("EFECTIVO", "20.00").aCreditoDe(cliente).unidad(unidad, 1000))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.detail").value("Una venta a crédito se paga entera a crédito"));
    vender(facturaACredito("50.00").pago("EFECTIVO", "0.00").unidad(unidad, 1000))
            .andExpect(status().isUnprocessableContent());
}

@Test
void lineaSuspendidaSinMotivoNoDiceNull() throws Exception {
    jdbc.update("UPDATE cliente SET estado_linea = 'SUSPENDIDA', estado_motivo = NULL WHERE id = ?", cliente);
    vender(facturaACredito("33.00").unidad(unidad, 1000))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.detail").value("La línea de crédito de " + RAZON + " está suspendida"));
}
```

En `sinEmpresaConLineaNoSeIndicaPlaca` el mensaje esperado pasa a `"La placa y el kilometraje solo van con una venta a crédito"`. Si `pago("EFECTIVO", "0.00")` lo rechaza antes la validación del DTO (monto mínimo), la segunda parte de `creditoMezcladoConOtroMedioSeRechaza` ya cumple con el 422/400 que devuelva: ajusta el `status()` al que responda, sin quitarla.

- [ ] **Step 2: Correr y ver que fallan**

Run: `cd api && ./mvnw -q test -Dtest=VentaACreditoTest`
Expected: FAIL en las 4 pruebas nuevas y en `sinEmpresaConLineaNoSeIndicaPlaca` (mensaje viejo).

- [ ] **Step 3: Implementar en `VentaService`**

- `validarPagos`: si algún pago es `CREDITO` y hay más de un pago → `ReglaDeNegocioException("Una venta a crédito se paga entera a crédito")`.
- Bloque 2b: la placa, el km, `validarLimites` y `cargar` solo con `clienteCredito != null`. Sin crédito, `unidadId` o `kilometraje` presentes → `"La placa y el kilometraje solo van con una venta a crédito"`. `empresaConLinea(...)` deja de usarse; bórralo si no queda otro uso.
- Mensaje de línea no activa: `"... está " + estado.toLowerCase()` y `": " + motivo` solo si el motivo no es nulo ni vacío.
- Actualizar el Javadoc de la clase de prueba y el comentario del bloque 2b.

- [ ] **Step 4: Correr y ver que pasan**

Run: `cd api && ./mvnw -q test -Dtest='VentaACreditoTest,VentaACreditoConcurrenteTest,AnulacionACreditoTest,VentaAtomicaTest'`
Expected: PASS.

- [ ] **Step 5: Commit** — `V2: al contado una empresa con linea vende sin placa y el credito no se mezcla`

---

### Task 2 (Tarea 2): Arreglos chicos de la API (#2, #4, #5, #12)

**Files:**
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/cliente/ClienteService.java:~96` (#2)
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/credito/CuentaCreditoController.java` (`descarga` y `documento`, #4)
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/comun/ManejadorDeErrores.java` (#5)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/VentaACreditoTest.java` (#2), `CuentaCreditoTest.java` (#4), nueva `api/src/test/java/pe/edu/tecsup/grifo/credito/AdjuntoGrandeTest.java` (#5), `comun/PermisosPorRolTest.java` (#12)

- [ ] **Step 1: Escribir las pruebas que fallan**

- `consultaDeDocumentoNoMuestraDisponibleNegativo` (VentaACreditoTest): `UPDATE cliente SET saldo_pendiente = 1200` (límite 1000) → `GET /clientes/documento/{RUC}` trae `$.creditoDisponible` = `0.0`.
- `documentoConNombreFueraDeLatin1SeDescargaConSuNombre` (CuentaCreditoTest): subir `constancia–pago.pdf` (raya larga U+2013) y descargarlo → la cabecera `Content-Disposition` contiene `filename*=UTF-8''constancia%E2%80%93pago.pdf`.
- `AdjuntoGrandeTest.archivoDeMasDe5MbResponde413EnEspanol`: `@SpringBootTest(webEnvironment = RANDOM_PORT)`, servidor real; el token del admin sale de `POST /api/v1/auth/login` con el usuario que crea `Escenario`. Subir 5.5 MB a `/clientes/{id}/pagos/{pagoId}/documentos` → 413 y `detail` = `"El archivo pesa más de 5 MB"`. Esta clase no puede ser `@Transactional`: limpia en `@AfterEach` lo que inserte.
- `PermisosPorRolTest`: tres filas nuevas:
  - `"GET, /api/v1/clientes/1/documentos/1, OPERADOR, DENEGADO"`
  - `"GET, /api/v1/clientes/1/cuenta, OPERADOR, DENEGADO"`
  - `"GET, /api/v1/clientes/1/comprobantes/descarga, OPERADOR, DENEGADO"`

Las filas de permisos pasan desde el inicio (cubren lo que ya existe): es esperado, y lo que prueban es que la matriz las tenga.

- [ ] **Step 2: Correr y ver que fallan** — Run: `cd api && ./mvnw -q test -Dtest='VentaACreditoTest,CuentaCreditoTest,AdjuntoGrandeTest,PermisosPorRolTest'` — Expected: FAIL en las tres primeras.

- [ ] **Step 3: Implementar**
  - #2: `.max(BigDecimal.ZERO)` sobre el disponible del `DocumentoConsultado`.
  - #4: `ContentDisposition.attachment().filename(nombre, StandardCharsets.UTF_8).build().toString()` en las dos respuestas.
  - #5: sobrescribir `handleMaxUploadSizeExceededException` en `ManejadorDeErrores` → `problema(HttpStatus.CONTENT_TOO_LARGE, "Archivo muy grande", "El archivo pesa más de 5 MB")`.

- [ ] **Step 4: Correr y ver que pasan** — mismo comando — Expected: PASS.

- [ ] **Step 5: Commit** — `V2: disponible sin negativos, nombres de adjunto en utf-8, 413 en espanol y permisos del operador`

---

### Task 3 (Tarea 3): Anular una venta de antes de V19 (#1)

**Files:**
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/credito/LibroCredito.java` (`anularConsumo`)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/AnulacionACreditoTest.java`

**Interfaces:**
- Consumes: `LibroCredito.periodos(Integer)` (la Tarea 4 cambia su implementación, no su firma).

- [ ] **Step 1: Escribir las pruebas que fallan**
  - `anularVentaDeAntesDeV19BajaElSaldoInicial`: una venta a crédito de S/ 80 con fecha de octubre y sin movimiento `CONSUMO`, un `SALDO_INICIAL` de S/ 300 en noviembre y `saldo_pendiente` 300. Anularla deja un `ANULACION` de 80 en el período de noviembre, ninguna devolución y saldo 220.
  - `anularVentaDeAntesDeV19ConSaldoInicialPagadoEnParte`: lo mismo con un pago de S/ 250 aplicado a noviembre. Baja 50 en noviembre, deja una devolución de 30 y el saldo queda en 0.

- [ ] **Step 2: Correr y ver que fallan** — Run: `cd api && ./mvnw -q test -Dtest=AnulacionACreditoTest` — Expected: FAIL (hoy va todo a devolución).

- [ ] **Step 3: Implementar** — en `anularConsumo`, si el mes de la venta no tiene período en el libro, usar el período del movimiento `SALDO_INICIAL` de la empresa (si existe). La anulación y la `pendiente` se toman de ese período.

- [ ] **Step 4: Correr y ver que pasan** — mismo comando — Expected: PASS.

- [ ] **Step 5: Commit** — `V2: anular una venta de antes de v19 baja el saldo inicial`

---

### Task 4 (Tarea 4): V21 y cálculo por mes en la base (#8)

**Files:**
- Create: `datos/migraciones/V21__indice_unidad_y_pago_idempotente.sql`
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/credito/LibroCredito.java` (`periodos`)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/ModeloCreditoTest.java`

**Interfaces:**
- Produces (lo usa la Tarea 6): columna `pago_cliente.uuid uuid NULL`, con índice único parcial `ux_pago_cliente_uuid ON pago_cliente (uuid) WHERE uuid IS NOT NULL`.
- Produces: índice `ix_venta_unidad_fecha ON venta (unidad_id, fecha_hora)`.

- [ ] **Step 1: Escribir la prueba que falla** — `v21CreaElIndiceDeUnidadYElUuidDePago`: en `pg_indexes` existen `ix_venta_unidad_fecha` y `ux_pago_cliente_uuid`.

- [ ] **Step 2: Correr y ver que falla** — Run: `cd api && ./mvnw -q test -Dtest=ModeloCreditoTest` — Expected: FAIL.

- [ ] **Step 3: Escribir V21** (comentario de cabecera en español, como V19 y V20) y reescribir `periodos` con una sola consulta agregada: `SELECT periodo, tipo, sum(monto) FROM movimiento_credito WHERE cliente_id = ? GROUP BY periodo, tipo`, con la misma salida que hoy (orden, escala 2 y reglas de estado).

Ruling del plan: el spec dice «calcular solo los meses con deuda», pero el estado de cuenta y el selector de meses necesitan todos los meses. La agregación en la base da el mismo resultado sin recorrer el historial en Java. Si eso fuera un error, el costo es bajo: los meses sin deuda pesan una fila agregada cada uno.

- [ ] **Step 4: Correr y ver que pasan** — Run: `cd api && ./mvnw -q test -Dtest='ModeloCreditoTest,CuentaCreditoTest,LineaCreditoTest,AnulacionACreditoTest'` — Expected: PASS (los saldos y estados por mes no cambian).

- [ ] **Step 5: Commit** — `V2: v21 con indice por unidad y uuid de pago; los meses del credito se suman en la base`

---

### Task 5 (Tarea 5): CSV con cantidad, devolución bloqueada y pagos del mes (#6, #9, #10)

**Files:**
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/credito/CuentaCreditoService.java` (`descarga`, `registrarDevolucion`, `cuenta`)
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/credito/DevolucionCreditoRepository.java`
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/credito/dto/CreditoDtos.java` (`PagoCreditoResponse`)
- Test: `DescargaCreditoTest.java`, `CuentaCreditoTest.java`

**Interfaces:**
- Produces (lo usa la Tarea 7): `PagoCreditoResponse` gana el último campo `BigDecimal aplicadoAlMes`. Vale lo aplicado al mes pedido en `GET /cuenta` y `null` en las demás respuestas.
- Produces: `DevolucionCreditoRepository.paraActualizar(Integer id)` con `@Lock(PESSIMISTIC_WRITE)`.

- [ ] **Step 1: Escribir las pruebas que fallan**
  - `resumenCsvTraeCantidadYUnidad` (DescargaCreditoTest): la cabecera de `resumen.csv` es `fecha;comprobante;tipo;placa;kilometraje;combustibles;cantidad;unidad;total;a_credito;estado_sunat`. Una venta de 10.000 gal tiene `10.000` y `gal` en esas columnas. Usa la unidad que ya muestran los tickets para GLP (L) y GNV (m³).
  - `pagoRepartidoMuestraLoAplicadoEnCadaMes` (CuentaCreditoTest): un pago de S/ 500 cubre 300 de octubre y 200 de noviembre. En la cuenta de octubre `$.pagos[0].aplicadoAlMes` = 300.00 y `$.pagos[0].monto` = 500.00; en la de noviembre `aplicadoAlMes` = 200.00.
  - `registrarDevolucionDosVecesNoLaReescribe` (CuentaCreditoTest): registrar la misma devolución dos veces → la segunda responde 422 `"La devolución ya está registrada"`, o el mensaje que ya da `DevolucionCredito.registrar`, y medio y referencia siguen siendo los primeros. Si `registrar` ya lo rechaza en secuencia, esta prueba pasa desde el inicio. El bloqueo se prueba en la revisión: la carga tiene que pasar por `paraActualizar`.

- [ ] **Step 2: Correr y ver que fallan** — Run: `cd api && ./mvnw -q test -Dtest='DescargaCreditoTest,CuentaCreditoTest'` — Expected: FAIL en CSV y en `aplicadoAlMes`.

- [ ] **Step 3: Implementar**
  - CSV: cantidad = la suma de los detalles con escala 3; si la venta mezcla productos, una fila por comprobante con la cantidad total y la unidad del primero.
  - `devolucionDe` carga con `paraActualizar` cuando es para registrar.
  - `cuenta` arma `aplicadoAlMes` desde `movimientos.aplicacionesDe(pagoId)` filtrado al período.

- [ ] **Step 4: Correr y ver que pasan** — mismo comando — Expected: PASS.

- [ ] **Step 5: Commit** — `V2: el resumen trae la cantidad, la devolucion se bloquea y la cuenta muestra lo aplicado al mes`

---

### Task 6 (Tarea 6): Pago idempotente en la API (#13, parte API)

**Files:**
- Modify: `credito/PagoCliente.java` (campo `uuid`), `credito/PagoClienteRepository.java` (`Optional<PagoCliente> porUuid(UUID)`), `credito/dto/CreditoDtos.java` (`PagoRequest` gana `UUID uuid`, opcional), `credito/CuentaCreditoService.java` (`registrarPago`), `credito/CuentaCreditoController.java` (`pagar`)
- Test: `CuentaCreditoTest.java`

**Interfaces:**
- Consumes: columna `pago_cliente.uuid` (Tarea 4).
- Produces (lo usa la Tarea 7): `POST /clientes/{id}/pagos` acepta `"uuid"`. Un `uuid` nuevo → 201; el mismo `uuid` otra vez → 200 con el mismo pago y sin otro movimiento.

- [ ] **Step 1: Escribir las pruebas que fallan**
  - `pagoRepetidoConElMismoUuidSeRegistraUnaVez`: dos POST con el mismo `uuid` y S/ 100 → el primero responde 201 y el segundo 200 con el mismo `$.id`; en `pago_cliente` hay 1 fila y el saldo bajó 100.
  - `pagoSinUuidSigueFuncionando`: POST sin `uuid` → 201.

- [ ] **Step 2: Correr y ver que fallan** — Run: `cd api && ./mvnw -q test -Dtest=CuentaCreditoTest` — Expected: FAIL.

- [ ] **Step 3: Implementar**
  - `registrarPago` devuelve `Registro(PagoCreditoResponse pago, boolean nuevo)` (record interno del servicio) y el controlador elige 201 o 200.
  - La búsqueda por `uuid` va después de bloquear al cliente (`paraActualizar`), así dos envíos a la vez se ordenan.

- [ ] **Step 4: Correr y ver que pasan** — Run: `cd api && ./mvnw -q test -Dtest='CuentaCreditoTest,BloqueoDeClienteTest'` — Expected: PASS.

- [ ] **Step 5: Commit** — `V2: el pago de credito con el mismo uuid se registra una sola vez`

---

### Task 7 (Tarea 7): Panel de crédito (#7, #10 y #13 en la web)

**Files:**
- Modify: `web/configuracion/views.py` (`credito`, `credito_documento`, `credito_unidad`, `_a_credito`, `credito_pago`)
- Modify: `web/plantillas/configuracion/linea_credito.html` (pagos del mes, formulario de pago)
- Test: `web/configuracion/tests.py` (`LineaDeCreditoPanelTests`)

**Interfaces:**
- Consumes: `aplicadoAlMes` (Tarea 5) y `uuid` en el pago (Tarea 6).

- [ ] **Step 1: Escribir las pruebas que fallan** (con `ApiSimulada`, como las vecinas)
  - `test_mes_invalido_muestra_mensaje_y_no_falla`: `?mes=2026-13` y `?mes=abc` → 200 y un mensaje de error. A la API no se le pide ese mes.
  - `test_documento_que_no_existe_vuelve_con_mensaje`: la API responde 404 al documento → redirección a la página de crédito con el mensaje.
  - `test_producto_no_numerico_en_la_placa_da_mensaje`: `productos=abc` → mensaje, sin llamar a la API.
  - `test_redireccion_codifica_el_mes`: `_a_credito(1, "2026-11&x=1")` → `Location` termina en `?mes=2026-11%26x%3D1`.
  - `test_pagos_del_mes_muestran_lo_aplicado`: un pago con `monto` 500 y `aplicadoAlMes` 300 → la página muestra `S/ 300.00` y `de S/ 500.00`.
  - `test_el_pago_envia_el_uuid_del_formulario`: POST con `uuid=<uuid>` → la API recibe ese `uuid`; la página trae un `<input type="hidden" name="uuid">` con un valor nuevo en cada carga.

- [ ] **Step 2: Correr y ver que fallan** — Run: `cd web && python manage.py test configuracion` — Expected: FAIL en las 6.

- [ ] **Step 3: Implementar**
  - `mes`: validar con `^\d{4}-(0[1-9]|1[0-2])$`.
  - `ErrorApi`: capturarlo en `credito_documento`.
  - `credito_unidad`: proteger el `int()` de los productos.
  - `_a_credito`: armar la URL con `urlencode`.
  - Plantilla: el `uuid` en un `<input type="hidden">` generado en la vista con `uuid.uuid4()`; el botón «Registrar pago» se desactiva al enviar (`onsubmit` que pone `disabled` al botón); en los pagos, `aplicadoAlMes` en grande y «de S/ total» en suave cuando difieren.

- [ ] **Step 4: Correr y ver que pasan** — Run: `cd web && python manage.py test` — Expected: PASS, toda la suite web.

- [ ] **Step 5: Commit** — `V2: el panel de credito valida el mes, no falla con datos invalidos y no registra pagos dobles`

---

### Task 8 (Tarea 8): Terminal: flota solo con crédito (regla y #11)

**Files:**
- Modify: `web/estaticos/js/terminal.js` (`pintarFlota`, `flotaCompleta`, `cuerpoDeVenta`, y `pintarPagoYComprobante` para repintar al cambiar de medio)
- Modify: `web/plantillas/playa/terminal.html:70` (comentario)
- Test: `web/playa/tests.py` (solo lo que el HTML expone); la lógica JS se verifica a mano en el paso 4.

**Interfaces:**
- Consumes: la regla de la Tarea 1 (la API rechaza placa al contado).

- [ ] **Step 1: Cambiar las funciones**
  - Una sola condición, `function pideFlota() { var d = venta.documento; return !!(d && d.valido && d.clienteCreditoId && venta.medio === "CREDITO"); }`, la usan `pintarFlota` (mostrar `#datos-flota`), `flotaCompleta` y `cuerpoDeVenta` (enviar `unidadId` y `kilometraje`).
  - El aviso «sin placas autorizadas» solo con `pideFlota()`.
  - El aviso de línea no activa queda, pero no bloquea Generar.
  - Al cambiar de medio se repinta la flota.

- [ ] **Step 2: Correr las pruebas del panel** — Run: `cd web && python manage.py test playa` — Expected: PASS.

- [ ] **Step 3: Revisar la sintaxis** — Run: `node --check web/estaticos/js/terminal.js` — Expected: sin salida.

- [ ] **Step 4: Verificar a mano** con la API y el panel locales sobre la base temporal y una empresa con línea y dos placas:
  1. RUC con efectivo: no aparecen placa ni km, y Generar emite la factura.
  2. Con Crédito: aparecen, y Generar espera la placa y el km.
  3. Con la línea suspendida y efectivo: se ve el aviso y se emite.
  4. RUC inválido con boleta: Generar no espera placa.

  Anota el resultado en el ledger.

- [ ] **Step 5: Commit** — `V2: la terminal pide placa y kilometraje solo en una venta a credito`

---

### Task 9 (Tarea 9): Documentación y suite completa

**Files:**
- Modify: `docs/v2/backend.md` 4.15 (regla de venta: contado libre y crédito sin mezcla; V21; pago idempotente; `aplicadoAlMes`; CSV con cantidad)
- Modify: `docs/reportes/2026-11-06-pendientes-lineas-de-credito.md`: en «Seguimiento», cada uno de los puntos 1–13 va «Cerrado» con su commit. R1 y R2 van «Ya no aplican: regla del 07/11/26».

- [ ] **Step 1: Actualizar los dos documentos.**
- [ ] **Step 2: Suite de la API** — Run: `cd api && ./mvnw -q verify > ../.superpowers/api.log 2>&1; tail -40 ../.superpowers/api.log` — Expected: BUILD SUCCESS. La única falla aceptable es `ConcurrenciaDeJornadaTest` (E1, reloj de Docker), y solo en la Mac; si aparece, anótala por nombre.
- [ ] **Step 3: Suite web** — Run: `cd web && python manage.py test` — Expected: OK.
- [ ] **Step 4: Commit** — `V2: documentacion de credito al contado y cierre de los 13 pendientes`
