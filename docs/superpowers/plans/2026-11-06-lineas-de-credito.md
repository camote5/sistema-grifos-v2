# Líneas de crédito para empresas clientes — plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** líneas de crédito mensuales por empresa, con padrón de placas, corte automático el día 1, pagos con adjuntos, devoluciones, factura a crédito correcta ante SUNAT y descarga de comprobantes por día, semana o mes.

**Architecture:** paquete nuevo `api/.../credito/` con un **libro de movimientos por período** (`movimiento_credito`): saldo inicial, consumo, anulación, pago y anulación de pago, cada uno con su mes. La deuda de un período y su estado se calculan de ese libro. `cliente.saldo_pendiente` sigue siendo la deuda total y se mantiene en la misma transacción. La venta valida la línea, la placa y los topes con la fila del cliente bloqueada (`ClienteRepository.paraActualizar`, ya existe). El panel y la terminal (Django) son clientes de esos endpoints.

**Tech Stack:** Java 21, Spring Boot 4.1, PostgreSQL 17 + Flyway (V19), Django 6.1 (panel y terminal), JavaScript sin dependencias (`terminal.js`).

**Spec:** `docs/superpowers/specs/2026-11-06-lineas-de-credito-design.md` (léelo antes de empezar; manda sobre este plan).

## Global Constraints

- Rama `api/v2-lineas-de-credito`. Commits `V2: <qué hace>` terminados con `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. **Sin push ni PR** hasta que el dueño lo pida.
- Regla 8 de `AGENTS.md`: solo los puntos del spec; agregar líneas, no reescribir; avisar antes de tocar otra cosa.
- Una sola migración nueva: `datos/migraciones/V19__lineas_de_credito.sql`. No se edita ninguna anterior.
- Montos `BigDecimal` / `numeric(12,2)`. Fechas con `comun/Fechas` (`Fechas.ahora()`, `Fechas.ZONA` = America/Lima).
- **Período** = mes calendario en hora de Lima, del día 1 00:00 al último día; se representa con `LocalDate` del día 1 (`2026-11-01`). Una línea nueva entra en el período del mes en curso.
- Estados de la línea: `ACTIVA`, `SUSPENDIDA`, `DESHABILITADA`. Estados del período: `PENDIENTE`, `PARCIAL`, `PAGADO`.
- Medios de pago de una cobranza: `EFECTIVO`, `TARJETA`, `TRANSFERENCIA`, `BILLETERA`, `DEPOSITO`.
- Adjuntos: `application/pdf`, `image/jpeg` o `image/png`, ≤ 5 MB, verificados también por sus primeros bytes. Solo ADMIN y DUENO los ven.
- **Sin saldo a favor:** un pago mayor que la deuda → 422.
- Venta a crédito: siempre **FACTURA**, con unidad del padrón y kilometraje (entero ≥ 0).
- Corte: al terminar el día 1 (desde las 00:00 del día 2, hora de Lima) se evalúa el mes anterior; idempotente vía `corte_credito`.
- Placa normalizada: mayúsculas, sin espacios ni guiones, 6 o 7 caracteres alfanuméricos (`ABC123`, `A1B234`).
- Las pruebas de la API van contra la base temporal: `/private/tmp/claude-501/-Users-rufco/f45108a8-e486-4a96-85aa-42f4640233ee/scratchpad/verify-api-temporal.sh [-Dtest=…]` (Docker con `grifo2_db` arriba). Web: `cd web && .venv/bin/python manage.py check && .venv/bin/python manage.py test`.
- Si VS Code está abierto y Maven dice "Unresolved compilation problem": `./mvnw clean`.
- Rutas nuevas en `SeguridadConfig` (antes de la regla `GET /api/v1/clientes/**` de la línea 143) y en `PermisosPorRolTest`.

## Review Focus

1. **Dos ventas a crédito simultáneas de la misma placa** que juntas superan el tope por día: solo una pasa. Prueba en Task 3 (`dosVentasSimultaneasNoSuperanElTopeDelDia`).
2. **Venta a las 23:59 del último día del mes** (hora de Lima): cuenta en ese mes, no en el siguiente. Prueba en Task 4 (`ventaDeLaUltimaNocheEsDeEseMes`).
3. **Pago que cubre exactamente dos períodos con céntimos** (por ejemplo 1,234.56 + 0.44): ambos quedan `PAGADO` con deuda 0.00. Prueba en Task 4 (`pagoExactoCubreDosPeriodos`).
4. **Placa escrita de otra forma** (`abc-123`, ` ABC 123 `): se reconoce como `ABC123`, tanto al registrarla como al vender. Prueba en Task 2 (`laPlacaSeNormaliza`).
5. **Adjunto renombrado** (un ejecutable llamado `contrato.pdf`): se rechaza por su contenido, no solo por su nombre. Prueba en Task 4 (`adjuntoQueNoEsPdfSeRechaza`).

---

### Task 1: Modelo de datos V19 y entidades

**Files:**
- Create: `datos/migraciones/V19__lineas_de_credito.sql`
- Create (en `api/src/main/java/pe/edu/tecsup/grifo/credito/`): `UnidadCliente.java`, `UnidadClienteRepository.java`, `MovimientoCredito.java`, `MovimientoCreditoRepository.java`, `PagoCliente.java`, `PagoClienteRepository.java`, `DevolucionCredito.java`, `DevolucionCreditoRepository.java`, `DocumentoAdjunto.java`, `DocumentoAdjuntoRepository.java`, `HistorialLinea.java`, `HistorialLineaRepository.java`, `CorteCredito.java`, `CorteCreditoRepository.java`
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/cliente/Cliente.java` (campos de estado de la línea)
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/venta/Venta.java` (unidad y kilometraje)
- Modify: `api/src/test/java/pe/edu/tecsup/grifo/GrifoApiApplicationTests.java:34-35` (41 → 48 tablas)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/ModeloCreditoTest.java`

**Interfaces:**
- Produces (SQL de V19):
  - `cliente`:
    - columnas nuevas: `estado_linea varchar(13) NOT NULL DEFAULT 'ACTIVA' CHECK (estado_linea IN ('ACTIVA','SUSPENDIDA','DESHABILITADA'))`, `estado_motivo varchar(200)`, `estado_por int REFERENCES usuario(id)` (NULL = sistema), `estado_desde timestamptz NOT NULL DEFAULT now()`, `estado_por_sistema boolean NOT NULL DEFAULT false`;
    - **quitar** el CHECK `saldo_pendiente <= limite_credito` (verificar su nombre con `\d cliente`; por defecto `cliente_check`).
  - `unidad_cliente(id serial PK, cliente_id int NOT NULL REFERENCES cliente, placa varchar(7) NOT NULL, descripcion varchar(100), activa boolean NOT NULL DEFAULT true, tope_por_carga numeric(12,2) CHECK (>0), tope_por_dia numeric(12,2) CHECK (>0), UNIQUE (cliente_id, placa))`.
  - `unidad_cliente_producto(unidad_id int REFERENCES unidad_cliente, producto_id int REFERENCES producto, PRIMARY KEY (unidad_id, producto_id))`. Sin filas = todos los combustibles.
  - `venta`: `unidad_id int REFERENCES unidad_cliente`, `kilometraje int CHECK (kilometraje >= 0)`.
  - `pago_cliente` (de V1):
    - agregar `observacion varchar(200)`, `anulado boolean NOT NULL DEFAULT false`, `anulado_motivo varchar(200)`, `anulado_por int REFERENCES usuario`, `anulado_en timestamptz`;
    - reemplazar el CHECK de `medio_pago` por los 5 medios de Global Constraints.
  - `movimiento_credito(id bigserial PK, cliente_id int NOT NULL REFERENCES cliente, periodo date NOT NULL CHECK (extract(day FROM periodo) = 1), tipo varchar(15) NOT NULL CHECK (tipo IN ('SALDO_INICIAL','CONSUMO','ANULACION','PAGO','ANULACION_PAGO')), monto numeric(12,2) NOT NULL CHECK (monto > 0), venta_id bigint REFERENCES venta, pago_id int REFERENCES pago_cliente, fecha timestamptz NOT NULL, registrado_por int REFERENCES usuario)`, con índice `(cliente_id, periodo)`.
  - `devolucion_credito(id serial PK, cliente_id int NOT NULL REFERENCES cliente, venta_id bigint NOT NULL REFERENCES venta, monto numeric(12,2) NOT NULL CHECK (monto > 0), estado varchar(10) NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','REGISTRADA')), creada_en timestamptz NOT NULL, medio_pago varchar(15), referencia varchar(50), devuelta_en timestamptz, registrada_por int REFERENCES usuario)`.
  - `documento_adjunto(id serial PK, pago_id int REFERENCES pago_cliente, devolucion_id int REFERENCES devolucion_credito, nombre varchar(150) NOT NULL, tipo_contenido varchar(30) NOT NULL, contenido bytea NOT NULL, subido_por int NOT NULL REFERENCES usuario, subido_en timestamptz NOT NULL, CHECK ((pago_id IS NULL) <> (devolucion_id IS NULL)))`.
  - `historial_linea_credito(id serial PK, cliente_id int NOT NULL REFERENCES cliente, estado_anterior varchar(13), estado_nuevo varchar(13), limite_anterior numeric(12,2), limite_nuevo numeric(12,2), motivo varchar(200) NOT NULL, por int REFERENCES usuario, en timestamptz NOT NULL)`. `por` NULL = sistema.
  - `corte_credito(mes date PRIMARY KEY, ejecutado_en timestamptz NOT NULL)`.
  - **Saldo inicial:** `INSERT INTO movimiento_credito (cliente_id, periodo, tipo, monto, fecha) SELECT id, date_trunc('month', now() AT TIME ZONE 'America/Lima')::date, 'SALDO_INICIAL', saldo_pendiente, now() FROM cliente WHERE saldo_pendiente > 0;`
- Produces (Java): entidades JPA con getters, mapeadas 1:1. `Cliente` agrega `getEstadoLinea()`, `getEstadoMotivo()`, `isEstadoPorSistema()`, `cambiarEstado(String nuevo, String motivo, Integer por, boolean porSistema, OffsetDateTime ahora)` (sin lógica de negocio aún) y deja de lanzar en `cargar` por superar el límite si `saldo` > límite (eso lo valida Task 3). `Venta` agrega `asignarUnidad(UnidadCliente unidad, Integer kilometraje)`, `getUnidad()`, `getKilometraje()`.
  - Repositorios con `JpaRepository`. `MovimientoCreditoRepository` con `List<MovimientoCredito> porCliente(Integer clienteId)` ordenado por `periodo, id`.

- [ ] **Step 1: Write the failing test** `ModeloCreditoTest` (`@SpringBootTest @Transactional`, `Escenario`): crear un `UnidadCliente` y un `MovimientoCredito` para un cliente, guardarlos y releerlos. Assertions: `placa` = `"ABC123"`, `tipo` = `"CONSUMO"`, `periodo` = `2026-11-01`; y `jdbc.update("UPDATE cliente SET saldo_pendiente = limite_credito + 1 WHERE id = ?")` ya no lanza (se quitó el CHECK). En `GrifoApiApplicationTests`, la cuenta de tablas pasa de 41 a 48 (comentario: `+ unidad_cliente, unidad_cliente_producto, movimiento_credito, devolucion_credito, documento_adjunto, historial_linea_credito, corte_credito (V19)`).
- [ ] **Step 2: Run** `verify-api-temporal.sh -Dtest='ModeloCreditoTest,GrifoApiApplicationTests'` → FAIL (no compila / 41 tablas).
- [ ] **Step 3: Implement** la migración y las entidades según Interfaces.
- [ ] **Step 4: Run** lo mismo → PASS; luego `verify-api-temporal.sh` completo → todo PASS.
- [ ] **Step 5: Commit** `V2: modelo de datos de las lineas de credito`.

---

### Task 2: Padrón de unidades

**Files:**
- Create: `api/.../credito/Placas.java`, `api/.../credito/UnidadService.java`, `api/.../credito/UnidadController.java`, `api/.../credito/dto/CreditoDtos.java`
- Modify: `api/.../comun/SeguridadConfig.java` (regla de `/api/v1/clientes/*/unidades/**` antes de la línea 143)
- Modify: `api/src/test/java/pe/edu/tecsup/grifo/comun/PermisosPorRolTest.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/UnidadControllerTest.java`

**Interfaces:**
- Produces:
  - `static String Placas.normalizar(String texto)`: mayúsculas, sin espacios ni guiones; lanza `ReglaDeNegocioException("La placa debe tener 6 o 7 letras y números")` si no cumple `^[A-Z0-9]{6,7}$`.
  - `record UnidadRequest(@NotBlank String placa, @Size(max=100) String descripcion, BigDecimal topePorCarga, BigDecimal topePorDia, List<Integer> productos, Boolean activa)`.
  - `record UnidadResponse(Integer id, String placa, String descripcion, boolean activa, BigDecimal topePorCarga, BigDecimal topePorDia, List<Integer> productos, List<String> productosNombres)`.
  - `GET /api/v1/clientes/{id}/unidades` (ADMIN, DUENO), `POST` (ADMIN, 201) y `PUT /api/v1/clientes/{id}/unidades/{unidadId}` (ADMIN). Una placa repetida en la misma empresa → 409. No hay DELETE: se da de baja con `activa=false`.
  - `UnidadService.paraVender(Integer clienteId, Integer unidadId) -> UnidadCliente` (unidad activa de ese cliente, o 422 `"La placa no está autorizada para el crédito de <razón social>"`).

- [ ] **Step 1: Write the failing tests** (`UnidadControllerTest`, `@SpringBootTest @AutoConfigureMockMvc @Transactional`):
  - `adminRegistraUnaPlaca`: POST `{"placa":"abc-123","topePorCarga":200,"productos":[<producto>]}` → 201, `placa` = `"ABC123"`.
  - `laPlacaSeNormaliza` (Review Focus 4): `Placas.normalizar(" ABC 123 ")` = `"ABC123"`; `"abc-123"` = `"ABC123"`; `"AB-12"` lanza.
  - `placaRepetidaEsConflicto`: dos POST de `ABC123` → 409.
  - `operadorNoVeElPadron`: GET con token de operador → 403; filas nuevas en `PermisosPorRolTest`: `GET /api/v1/clientes/1/unidades` OPERADOR DENEGADO y DUENO PERMITIDO; `POST` DUENO DENEGADO.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement**.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `V2: padron de unidades autorizadas por empresa`.

---

### Task 3: Venta a crédito con placa, kilometraje y límites

**Files:**
- Create: `api/.../credito/LibroCredito.java` (registra movimientos y calcula períodos)
- Modify: `api/.../venta/dto/VentaDtos.java` (`VentaRequest` + `unidadId`, `kilometraje`; `VentaResponse` + `placa`, `kilometraje`)
- Modify: `api/.../venta/VentaService.java:135-150` (validaciones de crédito) y después de `ventas.save(venta)` (movimiento CONSUMO)
- Modify: `api/.../cliente/dto/ClienteDtos.java` (`DocumentoConsultado` + `lineaEstado`, `lineaMotivo`, `unidades`)
- Modify: `api/.../cliente/ClienteService.java:51-87` (`porDocumento` llena lo nuevo)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/VentaACreditoTest.java`

**Interfaces:**
- Consumes: `UnidadService.paraVender` (Task 2), entidades de Task 1.
- Produces:
  - `static LocalDate LibroCredito.periodoDe(OffsetDateTime fecha)`: día 1 del mes en hora de Lima.
  - `void LibroCredito.consumo(Cliente c, Venta v, BigDecimal monto, OffsetDateTime ahora)` → movimiento `CONSUMO`.
  - `BigDecimal LibroCredito.consumoDelDia(Integer unidadId, LocalDate dia)`: suma de lo cargado a crédito por la unidad ese día, sin ventas anuladas.
  - Reglas en `VentaService` cuando `aCredito > 0`, en este orden y todas con 422:
    1. `comprobante` debe ser `FACTURA`: «Una venta a crédito se emite con factura».
    2. Línea `ACTIVA`: «La línea de crédito de <razón social> está suspendida: <motivo>» o «… está deshabilitada: <motivo>».
    3. `unidadId` obligatorio y válido (`paraVender`).
    4. `kilometraje` obligatorio, entero ≥ 0: «Indica el kilometraje».
    5. Combustibles de los despachos dentro de los permitidos de la unidad: «La placa <placa> no puede cargar <producto>».
    6. `aCredito ≤ topePorCarga`: «El tope por carga de <placa> es S/ X».
    7. `consumoDelDia + aCredito ≤ topePorDia`: «A <placa> le quedan S/ X de su tope del día».
    8. Disponible (`Cliente.cargar`, ya existe).
  - Sin crédito, `unidadId` o `kilometraje` presentes → 422 «La placa y el kilometraje solo van con un pago a crédito».
  - `DocumentoConsultado` agrega `String lineaEstado`, `String lineaMotivo`, `List<UnidadVenta> unidades` con `record UnidadVenta(Integer id, String placa, String descripcion)` (solo activas), solo si `fuente = CLIENTE`.

- [ ] **Step 1: Write the failing tests** (`VentaACreditoTest`, `@SpringBootTest @AutoConfigureMockMvc @Transactional`, cliente con línea 1000 y una unidad `ABC123` con tope por carga 100 y por día 150):
  - `ventaACreditoGuardaPlacaYKilometraje`: FACTURA a crédito S/ 33 con `unidadId` y `kilometraje: 120500` → 201, `$.placa` = `"ABC123"`, `$.kilometraje` = 120500; existe un `movimiento_credito` `CONSUMO` de 33.00 en el período del mes.
  - `boletaACreditoSeRechaza`: BOLETA a crédito → 422 «Una venta a crédito se emite con factura».
  - `lineaSuspendidaNoVende`: `UPDATE cliente SET estado_linea='SUSPENDIDA', estado_motivo='Falta de pago del período 10/2026'` → 422 con ese motivo.
  - `placaDeOtraEmpresaNoVende`, `sinKilometrajeNoVende`, `combustibleNoPermitidoNoVende`, `superaElTopePorCarga` (S/ 120 → 422), `superaElTopeDelDia` (dos ventas de 80 → la segunda 422 «le quedan S/ 70.00»).
  - `dosVentasSimultaneasNoSuperanElTopeDelDia` (Review Focus 1): en una clase sin `@Transactional` (prefijo de `Escenario` propio y limpieza al final), dos hilos venden S/ 80 a la vez → una 201 y una 422.
  - `consultaDeDocumentoTraeEstadoYPlacas`: `GET /clientes/documento/<RUC>` → `$.lineaEstado` = `"ACTIVA"`, `$.unidades[0].placa` = `"ABC123"`.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement**. El tope del día se calcula después de `clientes.paraActualizar` (fila bloqueada), así dos ventas de la misma empresa se ordenan.
- [ ] **Step 4: Run** → PASS; suite completa → PASS (ajustar las pruebas existentes de crédito en `VentaControllerTest`/`VentaAtomicaTest` que vendían a crédito sin placa o con boleta: agregar unidad y kilometraje, sin cambiar lo que comprueban).
- [ ] **Step 5: Commit** `V2: venta a credito con placa, kilometraje y topes`.

---

### Task 4: Estado de cuenta, pagos y adjuntos

**Files:**
- Create: `api/.../credito/CuentaCreditoService.java`, `api/.../credito/CuentaCreditoController.java`, `api/.../credito/Adjuntos.java`
- Modify: `api/.../credito/LibroCredito.java`, `api/.../credito/dto/CreditoDtos.java`
- Modify: `api/.../comun/SeguridadConfig.java`, `PermisosPorRolTest.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/CuentaCreditoTest.java`

**Interfaces:**
- Produces:
  - `List<PeriodoCredito> LibroCredito.periodos(Integer clienteId)` con `record PeriodoCredito(LocalDate mes, BigDecimal cargado, BigDecimal pagado, BigDecimal pendiente, String estado)`:
    - `cargado` = SALDO_INICIAL + CONSUMO − ANULACION; `pagado` = PAGO − ANULACION_PAGO; `pendiente` = cargado − pagado.
    - Estado: `PAGADO` si pendiente = 0 y cargado > 0; `PARCIAL` si pagado > 0 y pendiente > 0; si no, `PENDIENTE`.
  - `GET /api/v1/clientes/{id}/periodos` → `List<PeriodoCredito>`. `GET /api/v1/clientes/{id}/cuenta?mes=AAAA-MM` → `EstadoDeCuenta(mes, estado, cargado, pagado, pendiente, deudaTotal, disponible, List<CargoCredito> cargos, List<PagoResponse> pagos, List<DevolucionResponse> devoluciones)`.
    - `CargoCredito(ventaId, fechaHora, comprobante (numeroCompleto), estadoSunat, placa, kilometraje, combustibles, monto, anulada)`.
  - `POST /api/v1/clientes/{id}/pagos` `{monto, medio, referencia, observacion}` → 201 `PagoResponse(id, fecha, monto, medio, referencia, observacion, anulado, anuladoMotivo, List<AdjuntoResponse> adjuntos, List<Aplicacion> aplicado)`:
    - Rechaza `monto > deudaTotal` → 422 «El pago supera la deuda (S/ X)».
    - Aplica a los períodos con pendiente, del más antiguo al más nuevo: un movimiento `PAGO` por período.
    - Baja `saldo_pendiente`.
    - Si la línea está `SUSPENDIDA` con `estado_por_sistema` y ya no queda pendiente en períodos anteriores al actual → `ACTIVA` por el sistema, motivo «Reactivada por pago», con historial.
  - `POST /api/v1/clientes/{id}/pagos/{pagoId}/anular` `{motivo}`:
    - Marca el pago anulado, crea movimientos `ANULACION_PAGO` espejo y sube `saldo_pendiente`, aunque supere el límite.
    - Si la línea está `ACTIVA` con `estado_por_sistema` y queda pendiente en un período anterior al actual → `SUSPENDIDA` por el sistema.
  - `POST /api/v1/clientes/{id}/pagos/{pagoId}/documentos` (multipart `archivo`) → 201 `AdjuntoResponse(id, nombre, tipoContenido, tamano, subidoEn)`. `GET /api/v1/clientes/{id}/documentos/{docId}` → el archivo.
  - `static String Adjuntos.validar(MultipartFile archivo)`: devuelve el tipo de contenido. Exige ≤ 5 MB y que los primeros bytes cuadren: `%PDF`, JPEG `FF D8 FF`, PNG `89 50 4E 47`. Si no, 422 «Solo se adjuntan PDF, JPG o PNG de hasta 5 MB».
  - Permisos: todo bajo `/api/v1/clientes/*/periodos`, `/cuenta`, `/pagos/**`, `/documentos/**`: GET ADMIN y DUENO; POST solo ADMIN. Con `spring.servlet.multipart.max-file-size=5MB` en `application.properties`.

- [ ] **Step 1: Write the failing tests** (`CuentaCreditoTest`):
  - `pagoAplicaAlPeriodoMasAntiguo`: consumos de 300 en octubre y de 200 en noviembre (movimientos insertados), pago de 350 → octubre `PAGADO`, noviembre `PARCIAL` con pendiente 150.00.
  - `pagoExactoCubreDosPeriodos` (Review Focus 3): 1234.56 en octubre y 0.44 en noviembre, pago de 1235.00 → los dos `PAGADO`, deuda 0.00.
  - `pagoMayorQueLaDeudaSeRechaza`: 422.
  - `pagoCompletoReactivaLaLineaSuspendidaPorElSistema` y `pagoNoReactivaLaSuspendidaPorElAdministrador`.
  - `pagoParcialNoReactiva`.
  - `anularPagoSubeLaDeudaYVuelveASuspender`: la deuda sube aunque supere el límite (disponible 0.00), y la línea reactivada por ese pago vuelve a `SUSPENDIDA`.
  - `ventaDeLaUltimaNocheEsDeEseMes` (Review Focus 2): `LibroCredito.periodoDe(2026-11-30T23:59-05:00)` = `2026-11-01`, y `2026-12-01T00:00-05:00` = `2026-12-01`.
  - `adjuntoPdfSeGuardaYSeDescarga`; `adjuntoQueNoEsPdfSeRechaza` (Review Focus 5: bytes `MZ` con nombre `contrato.pdf` → 422); `adjuntoDeMasDe5MbSeRechaza`; `operadorNoVePagos` (403).
  - `estadoDeCuentaListaLosComprobantesDelMes`: con dos ventas a crédito del mes → `cargos` con número de comprobante, placa y kilometraje.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement**.
- [ ] **Step 4: Run** → PASS; suite completa → PASS.
- [ ] **Step 5: Commit** `V2: estado de cuenta, pagos y adjuntos de las lineas de credito`.

---

### Task 5: Anular una venta a crédito y devoluciones

**Files:**
- Modify: `api/.../facturacion/ComprobanteService.java` (`anularConNotaDeCredito`: reemplazar el bloque de `abonar`)
- Modify: `api/.../credito/LibroCredito.java`, `CuentaCreditoService.java`, `CuentaCreditoController.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/AnulacionACreditoTest.java`

**Interfaces:**
- Produces:
  - `void LibroCredito.anularConsumo(Cliente c, Venta v, BigDecimal monto, OffsetDateTime ahora)`:
    - En el período de la venta, lo que esté pendiente baja con un movimiento `ANULACION` (hasta el pendiente) y `saldo_pendiente` baja lo mismo.
    - El resto crea una `DevolucionCredito` `PENDIENTE`.
    - `Cliente.abonar` deja de usarse aquí.
  - `POST /api/v1/clientes/{id}/devoluciones/{devId}/registrar` `{medio, referencia}` → la marca `REGISTRADA` con fecha y usuario. `POST /api/v1/clientes/{id}/devoluciones/{devId}/documentos` como los de pagos. ADMIN.

- [ ] **Step 1: Write the failing tests:**
  - `anularVentaDeUnPeriodoPendienteBajaLaDeuda`: deuda 100 sin pagar, se anula la venta de 40 → pendiente 60.00 y sin devolución.
  - `anularVentaDeUnPeriodoPagadoCreaDevolucion`: período pagado, se anula la de 40 → la deuda no cambia y hay una devolución `PENDIENTE` de 40.00.
  - `anularConPeriodoParcialParteYParte`: pendiente 10 y se anula una de 40 → `ANULACION` 10 y devolución 30.
  - `registrarDevolucion`: pasa a `REGISTRADA` y aparece en el estado de cuenta.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement**.
- [ ] **Step 4: Run** → PASS; suite completa (incluye `ComprobanteControllerTest`) → PASS.
- [ ] **Step 5: Commit** `V2: anulacion de ventas a credito y devoluciones`.

---

### Task 6: Estado de la línea, historial, corte mensual y alerta

**Files:**
- Create: `api/.../credito/LineaCreditoService.java`, `api/.../credito/LineaCreditoController.java`, `api/.../credito/CorteMensualDeCredito.java`
- Modify: `api/src/main/resources/application.properties` (`grifo.credito.corte.activo=true`, `grifo.credito.corte.intervalo=PT1H`)
- Modify: `api/src/test/resources/config/application.properties` (`grifo.credito.corte.activo=false`)
- Modify: `api/.../monitoreo/MonitoreoService.java` (alerta)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/LineaCreditoTest.java`

**Interfaces:**
- Produces:
  - `GET /api/v1/clientes/{id}/linea` → `LineaResponse(limite, deuda, disponible, estado, motivo, porSistema, desde, List<HistorialResponse> historial)`. El disponible nunca baja de 0.00.
  - `POST /api/v1/clientes/{id}/linea` `{estado, limite, motivo}` (ADMIN; `motivo` obligatorio): suspender, deshabilitar, reactivar o cambiar el límite. Escribe historial con `por` = el usuario y deja `estado_por_sistema` en false.
  - `int LineaCreditoService.ejecutarCorte(LocalDate hoy)`:
    - Si `hoy.getDayOfMonth() >= 2` y no existe `corte_credito` para el mes de `hoy`: suspende (por el sistema, con motivo «Falta de pago del período MM/AAAA») toda línea `ACTIVA` con pendiente en un período anterior al mes de `hoy`, y registra el corte.
    - Devuelve cuántas suspendió; si el corte ya está registrado, devuelve 0 y no hace nada.
  - `CorteMensualDeCredito`: `@Scheduled` con `initialDelay` 1 minuto (corre al arrancar) e intervalo `PT1H`, llama `ejecutarCorte(LocalDate.now(Fechas.ZONA))`.
  - Monitoreo: «N línea(s) de crédito suspendida(s) por falta de pago», con N = líneas `SUSPENDIDA` y `estado_por_sistema`.

- [ ] **Step 1: Write the failing tests:**
  - `elCorteSuspendeAQuienNoPago`: pendiente en octubre, `ejecutarCorte(2026-11-02)` → `SUSPENDIDA`, motivo «Falta de pago del período 10/2026».
  - `elCorteNoTocaAQuienPago`.
  - `elCorteDelDiaUnoNoCorre`: `ejecutarCorte(2026-11-01)` → 0 y sin registro.
  - `elCorteEsIdempotente`: dos llamadas el 02/11 → la segunda devuelve 0 y no duplica historial.
  - `reactivacionManualSobreviveAlReinicio`: suspendida por el corte del 02/11, el administrador la reactiva y otro `ejecutarCorte(2026-11-03)` → sigue `ACTIVA`. El corte de diciembre sí la vuelve a suspender si sigue debiendo.
  - `primerCorteTrasElDespliegue`: con solo `SALDO_INICIAL` del mes actual → no suspende.
  - `adminDeshabilitaConMotivoYQuedaEnElHistorial`; `sinMotivoEs400`.
  - `monitoreoAvisaLasSuspendidasPorFaltaDePago`.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement**.
- [ ] **Step 4: Run** → PASS; suite completa → PASS.
- [ ] **Step 5: Commit** `V2: estado de la linea de credito, corte mensual y alerta`.

---

### Task 7: Factura a crédito ante SUNAT

**Files:**
- Modify: `api/.../facturacion/DocumentoElectronico.java` (componente nuevo `FormaPago formaPago`, al final)
- Modify: `api/.../facturacion/EmisorComprobantes.java` (`documento()` arma la forma de pago)
- Modify: `api/.../facturacion/sunat/XmlUbl.java:105-109`
- Modify: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/Documentos.java`, `SunatBetaManualTest.java` (agregar `null` o una factura a crédito)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/XmlUblTest.java`

**Interfaces:**
- Produces:
  - `record DocumentoElectronico.FormaPago(BigDecimal montoPendiente, LocalDate vencimiento)`. Null = Contado.
  - `EmisorComprobantes.documento()`: si `c.getTipo()` = `01` y `venta.montoACredito() > 0`, crea `FormaPago(montoACredito, primer día del mes siguiente a la emisión, hora de Lima)`.
  - XML de la factura con forma de pago:
    - `<cac:PaymentTerms><cbc:ID>FormaPago</cbc:ID><cbc:PaymentMeansID>Credito</cbc:PaymentMeansID><cbc:Amount currencyID="PEN">X</cbc:Amount></cac:PaymentTerms>`;
    - `<cac:PaymentTerms><cbc:ID>FormaPago</cbc:ID><cbc:PaymentMeansID>Cuota001</cbc:PaymentMeansID><cbc:Amount currencyID="PEN">X</cbc:Amount><cbc:PaymentDueDate>AAAA-MM-DD</cbc:PaymentDueDate></cac:PaymentTerms>`.
  - Sin forma de pago, sigue `Contado` como hoy.

- [ ] **Step 1: Write the failing test** `XmlUblTest.facturaACreditoDeclaraLaCuota`: factura con `FormaPago(33.00, 2026-12-01)` →
  - `//cac:PaymentTerms[1]/cbc:PaymentMeansID` = `Credito` y `cbc:Amount` = `33.00`;
  - `//cac:PaymentTerms[2]/cbc:PaymentMeansID` = `Cuota001` y `cbc:PaymentDueDate` = `2026-12-01`;
  - y `facturaAlContadoSigueIgual`.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement**.
- [ ] **Step 4: Run** → PASS; suite completa → PASS. Prueba manual contra el beta con una factura a crédito: `GRIFO_SUNAT_BETA=1 ./mvnw -q test -Dtest=SunatBetaManualTest` → ACEPTADA (agregar el caso a esa prueba).
- [ ] **Step 5: Commit** `V2: la factura a credito declara su cuota ante sunat`.

---

### Task 8: Descarga de comprobantes por día, semana o mes

**Files:**
- Modify: `api/.../credito/CuentaCreditoService.java`, `CuentaCreditoController.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/credito/DescargaCreditoTest.java`

**Interfaces:**
- Produces:
  - `GET /api/v1/clientes/{id}/comprobantes/descarga?desde=AAAA-MM-DD&hasta=AAAA-MM-DD` (ADMIN y DUENO) → `application/zip`, `attachment; filename="<RUC>-<desde>-<hasta>.zip"`. El panel arma día, semana o mes con `desde` y `hasta`.
  - Rango > 31 días o `hasta < desde` → 422.
  - Contenido del zip:
    - por cada venta a crédito del cliente en el rango y cada nota de crédito que la anula: `<nombre>.xml` y `R-<nombre>.zip` si existen en `comprobante_archivo`;
    - `resumen.csv` (UTF-8, `;`) con `fecha;comprobante;tipo;placa;kilometraje;combustibles;total;a_credito;estado_sunat`.

- [ ] **Step 1: Write the failing test:** dos ventas a crédito en el rango y una fuera; con `comprobante_archivo` insertado para una → el zip trae su XML y `resumen.csv` con 2 filas; rango de 40 días → 422; operador → 403.
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS; suite completa → PASS.
- [ ] **Step 5: Commit** `V2: descarga de comprobantes de una linea de credito`.

---

### Task 9: Panel del administrador

**Files:**
- Create: `web/plantillas/configuracion/linea_credito.html`
- Modify: `web/configuracion/views.py` (vistas nuevas), `web/configuracion/urls.py`, `web/configuracion/cliente_api.py` (funciones nuevas), `web/plantillas/configuracion/clientes.html` (estado de la línea, disponible y enlace)
- Test: `web/configuracion/tests.py` (casos nuevos con la API simulada de `acceso/simulacion.py`)

**Interfaces:**
- Consumes: endpoints de Tasks 2, 4, 5, 6 y 8.
- Produces: `configuracion/clientes/<id>/credito/` (ADMIN y DUENO; las acciones solo ADMIN). La página muestra:
  - la cabecera (límite, deuda, disponible, estado y motivo) con el formulario de estado o límite;
  - el selector de mes con el estado de cuenta: cargos con comprobante, placa y kilometraje; pagos con sus adjuntos y el botón anular; devoluciones con el botón registrar;
  - el formulario de pago (monto, medio, referencia, observación y adjuntos opcionales);
  - el padrón de unidades (alta y edición);
  - la descarga por día, semana o mes;
  - el historial.
  - Las descargas y los adjuntos pasan por vistas de Django que llaman a la API con el token de la sesión (el navegador nunca ve el token).
- Estilos con las clases existentes de `estaticos/grifo.css`; si falta alguna, se agrega al final del archivo.

- [ ] **Step 1: Write the failing tests:**
  - `la_pagina_de_credito_muestra_estado_y_cargos`;
  - `registrar_pago_con_adjunto_llama_a_la_api` (multipart reenviado);
  - `el_dueno_ve_pero_no_registra_pagos`;
  - `la_descarga_del_mes_devuelve_el_zip`;
  - `la_lista_de_clientes_muestra_la_linea_suspendida`.
- [ ] **Step 2: Run** `cd web && .venv/bin/python manage.py test configuracion` → FAIL.
- [ ] **Step 3: Implement.** **Step 4: Run** → PASS; `manage.py check` y todos los tests web → PASS.
- [ ] **Step 5: Commit** `V2: pantalla de la linea de credito en el panel`.

---

### Task 10: Terminal de playa y ticket

**Files:**
- Modify: `web/estaticos/js/terminal.js` (bloque de crédito: líneas ~147-180 y el armado del cuerpo ~328-335)
- Modify: `web/plantillas/playa/terminal.html` (select de placa e input de kilometraje, ocultos por defecto)
- Modify: `web/plantillas/playa/ticket.html` (placa y kilometraje si existen)
- Test: `web/playa/tests.py`

**Interfaces:**
- Consumes: `DocumentoConsultado.lineaEstado`, `lineaMotivo`, `unidades` (Task 3); `VentaResponse.placa`, `kilometraje`.
- Produces, en la terminal:
  - Con una empresa de crédito, el botón Crédito aparece solo si `lineaEstado` = `ACTIVA`. Si no, se muestra el motivo y Crédito queda oculto.
  - Al elegir Crédito: se fija **Factura**, aparecen «Placa» (select con las unidades) y «Kilometraje», y no se puede cobrar sin ambos.
  - El cuerpo de la venta lleva `unidadId` y `kilometraje`.
  - El ticket imprime «Placa: ABC123 · Km: 120500».

- [ ] **Step 1: Write the failing tests:** `la_terminal_trae_los_campos_de_placa_y_kilometraje` (el HTML los contiene, ocultos) y `el_ticket_muestra_placa_y_kilometraje` (con una venta simulada que los trae).
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS; todos los tests web → PASS.
- [ ] **Step 5: Commit** `V2: la terminal pide placa y kilometraje en la venta a credito`.

---

### Task 11: Documentación y prueba de punta a punta

**Files:**
- Modify: `docs/v2/backend.md` (sección nueva 4.15 «Líneas de crédito», 4.3 y 4.4 en lo que cambia; 5 permisos; 7 pendientes: capas 4–7 y PDF)

- [ ] **Step 1:** Documentar: modelo (libro por período), reglas de la venta a crédito, corte, pagos y devoluciones, factura a crédito, descarga y permisos.
- [ ] **Step 2:** Suites completas: API (`verify-api-temporal.sh`) y web → PASS.
- [ ] **Step 3: Punta a punta en local** (respaldar antes la base con `pg_dump`):
  1. Levantar con las tareas de VS Code o a mano.
  2. En el panel: empresa de taxis con línea de 10,000, dos placas con topes.
  3. En la terminal: venta a crédito con placa y kilometraje → factura, ticket con placa, disponible baja.
  4. Registrar un pago parcial con un PDF.
  5. `ejecutarCorte` simulado (llamada a la API o prueba) → suspendida → pago completo → reactivada.
  6. Descargar el mes.
  7. La terminal ya no ofrece Crédito con la línea suspendida.
- [ ] **Step 4: Commit** `V2: documenta las lineas de credito`. Sin push.
