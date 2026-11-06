# Emisor propio a SUNAT (SEE-Del Contribuyente) — plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** que GRIFO firme cada boleta, factura y nota de crédito al vender y la envíe sola, en segundo plano, al servicio web de SUNAT (beta ahora), guardando XML y CDR, con consulta automática de los dudosos, alertas y una consulta en el chat de IA.

**Architecture:** un adaptador `ProveedorSunat` (paquete `facturacion/sunat`) detrás de la interfaz `ProveedorElectronico` que ya usa la cola (`EmisorComprobantes`). El contrato gana tres capacidades opcionales (firmar localmente, enviar un XML ya firmado, informar el certificado) con implementación por defecto, así el `PseSimulado` y todas las pruebas actuales siguen igual. El XML firmado se guarda una sola vez y los reintentos envían ese mismo archivo.

**Tech Stack:** Java 21 y Spring Boot 4.1 (sin dependencias nuevas: `javax.xml.crypto`, `javax.xml.parsers`, `java.util.zip`, `java.net.http`, `com.sun.net.httpserver` en pruebas), PostgreSQL 17 + Flyway, Python 3.14 + FastAPI en `ia/`.

**Spec:** `docs/superpowers/specs/2026-11-03-emisor-see-sunat-design.md` (léelo antes de empezar).

## Global Constraints

- **Solo local:** commits `V2: <qué hace>` en la rama `api/v2-emisor-see-sunat`, terminados con `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. **Nada de push, PR ni fusión.**
- Regla 8 de `AGENTS.md`: solo los archivos y líneas que nombra cada tarea; agregar líneas al lado de las existentes, no reescribir ni reformatear. Si algo obliga a tocar otro punto, detenerse y avisar.
- `pom.xml` no cambia: sin dependencias nuevas.
- Con `grifo.facturacion.proveedor=simulado` (valor por defecto) el comportamiento actual no cambia: venta síncrona, ACEPTADO con hash y QR en la respuesta. Todas las pruebas existentes deben seguir pasando sin modificarlas.
- La venta nunca espera a SUNAT ni falla por la firma o el certificado.
- Una vez firmado, el XML de un comprobante no cambia; nunca se reenvía con otro contenido.
- Ningún certificado, clave de certificado ni clave SOL en el repositorio, en logs ni en respuestas de la API. Certificados de prueba se generan en tiempo de prueba con `keytool` (viene con el JDK), en un directorio temporal.
- Las pruebas automáticas no usan internet. La prueba contra el beta real solo corre con `GRIFO_SUNAT_BETA=1`.
- Dinero con `BigDecimal`/`numeric`. Identificadores en español sin tildes ni ñ; comentarios y textos en español.
- Variables de entorno (con su valor por defecto en `application.properties`): `GRIFO_PSE=sunat`, `GRIFO_SUNAT_URL` (`https://e-beta.sunat.gob.pe/ol-ti-itcpfegem-beta/billService`), `GRIFO_SUNAT_URL_CONSULTA` (vacío), `GRIFO_SUNAT_USUARIO` (`MODDATOS`), `GRIFO_SUNAT_CLAVE` (`MODDATOS`), `GRIFO_SUNAT_CERTIFICADO` (vacío), `GRIFO_SUNAT_CERTIFICADO_CLAVE` (vacío). El spec pide `.env.example`, pero la API no tiene uno: se documentan en `application.properties` y en `docs/v2/backend.md`, como `GRIFO_DOCUMENTOS_TOKEN`.
- Plazos de envío: 3 días calendario factura y su nota; 7 días boleta y su nota, contados desde el día siguiente a la emisión (vence al inicio del día `fecha_emision + plazo + 1`, hora de Lima).
- `./mvnw verify` corre contra una base temporal, nunca contra `grifo_v2`:
  `docker exec grifo2_db createdb -U grifo grifo_v2_pruebas && GRIFO_DB_URL=jdbc:postgresql://localhost:5433/grifo_v2_pruebas ./mvnw verify; docker exec grifo2_db dropdb -U grifo grifo_v2_pruebas`
- Pruebas de `ia/`: `cd ia && .venv/bin/python -m unittest discover -s pruebas -t .` El chat de IA real no se prueba en esta etapa (solo en la VM, al fusionar).
- Gotchas del proyecto: en pruebas `@Transactional` la API se une a la transacción de la prueba, así que todo lo asíncrono se prueba en clases **sin** `@Transactional` que limpian lo suyo (como `VentaAtomicaTest`); llamar `PseSimulado.reiniciar()` antes de cada prueba que use el simulado; el `Escenario` crea su propia estación.

## Review Focus

1. **SUNAT responde algo que no es SOAP** (HTML de mantenimiento, 502, cuerpo vacío): el comprobante sigue en cola (ERROR_TEMPORAL), nunca RECHAZADO. Prueba en Task 4 (`noSoapEsErrorTemporal`).
2. **Nombre del cliente con `&`, `<`, comillas, tildes o ñ** ("Ñandú & Hijos <S.A.C.>"): XML bien formado y firma válida. Prueba en Task 3 (`firmaValidaConCaracteresEspeciales`).
3. **Venta de varias líneas con céntimos que redondean** (GNV en m³ + Regular por importe): en el XML, la suma de las líneas y los totales coinciden exactamente con `gravada`, `igv` y `total` guardados del comprobante. Prueba en Task 2 (`totalesCuadranConElComprobante`).
4. **Certificado ausente, vencido o con clave equivocada al arrancar:** la API arranca, la venta responde 201, el comprobante queda sin firmar en cola y hay alerta. Pruebas en Task 5 (`sinCertificadoArrancaYNoFirma`) y Task 6 (`ventaSeRegistraAunqueLaFirmaFalle`).
5. **El envío en segundo plano y la cola toman el mismo comprobante a la vez:** SUNAT recibe un solo `sendBill`. Prueba en Task 6 (`envioEnSegundoPlanoYColaNoDuplican`).

---

### Task 1: Contrato del proveedor y almacenamiento del XML y el CDR

**Files:**
- Create: `datos/migraciones/V18__archivos_de_comprobante.sql`
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/ArchivoComprobante.java`
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/ArchivoComprobanteRepository.java`
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/ProveedorElectronico.java`
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/PseSimulado.java` (solo agregar `null` como último argumento en sus dos `new Respuesta(...)`)
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/Comprobante.java` (campo nuevo, `registrar`, métodos nuevos)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/ComprobanteEnDudaTest.java`

**Interfaces:**
- Produces:
  - SQL: tabla `comprobante_archivo(comprobante_id bigint PRIMARY KEY REFERENCES comprobante(id), nombre varchar(60) NOT NULL, xml bytea NOT NULL, firmado_en timestamptz NOT NULL, cdr bytea, cdr_en timestamptz)`; `ALTER TABLE comprobante ADD COLUMN en_duda_desde timestamptz;`
  - `ProveedorElectronico.Resultado` agrega `EN_DUDA` (SUNAT dice que ya lo tiene registrado, o no se puede confirmar) y `NO_DISPONIBLE` (el proveedor no tiene servicio de consulta).
  - `ProveedorElectronico.Respuesta` agrega el componente final `byte[] cdr`; fábricas nuevas `static Respuesta enDuda(String codigo, String mensaje)` y `static Respuesta noDisponible()`.
  - `record ProveedorElectronico.Firmado(String nombre, byte[] xml, String hash, String qr)`.
  - Métodos por defecto en `ProveedorElectronico`: `boolean firmaLocal()` → `false`; `Firmado firmar(DocumentoElectronico doc)` → `UnsupportedOperationException`; `Respuesta enviarFirmado(DocumentoElectronico doc, Firmado firmado)` → `enviar(doc)`; `Optional<OffsetDateTime> venceCertificado()` → vacío; `boolean faltaCertificado()` → `false`.
  - `ArchivoComprobante` (entidad JPA de `comprobante_archivo`, `@Id Long comprobanteId`): `static ArchivoComprobante de(Long comprobanteId, Firmado firmado, OffsetDateTime ahora)`, `void guardarCdr(byte[] cdr, OffsetDateTime ahora)`, getters `getNombre()`, `getXml()`, `getCdr()`. `ArchivoComprobanteRepository extends JpaRepository<ArchivoComprobante, Long>`.
  - `Comprobante`: columna `enDudaDesde` (`en_duda_desde`); `void firmado(String hash, String qr)`; `boolean enDuda()`; `OffsetDateTime getEnDudaDesde()`. `registrar` con `EN_DUDA`: estado sigue ENVIADO, guarda código y mensaje, fija `enDudaDesde` si estaba vacío. Con ACEPTADO, OBSERVADO o RECHAZADO limpia `enDudaDesde`. `NO_DISPONIBLE` se trata como `ERROR_TEMPORAL`.

- [ ] **Step 1: Write the failing test** `ComprobanteEnDudaTest` (unitario, sin Spring; mismo paquete para usar los métodos de paquete):
  - `enDudaSigueEnviadoYGuardaDesde`: tras `reclamar` y `registrar(Respuesta.enDuda("1033", "registrado previamente"), t1)` → `getEstado()` es `ENVIADO`, `enDuda()` es `true`, `getEnDudaDesde()` es `t1`, `getCodigoRespuesta()` es `"1033"`; un segundo `registrar(enDuda, t2)` deja `getEnDudaDesde()` en `t1`.
  - `aceptadoLimpiaLaDuda`: después de lo anterior, `registrar(ACEPTADO con hash "H")` → estado `ACEPTADO`, `enDuda()` `false`, `getHash()` `"H"`.
  - `firmadoGuardaHashYQrSinCambiarElEstado`: `firmado("H1", "QR1")` en uno `PENDIENTE` → hash y qr guardados, estado `PENDIENTE`.
- [ ] **Step 2: Run** `cd api && ./mvnw -q test -Dtest=ComprobanteEnDudaTest` → FAIL (no compila: `enDuda`, `firmado`, `Respuesta.enDuda` no existen).
- [ ] **Step 3: Implement** la migración, la entidad y el repositorio, los cambios del contrato y de `Comprobante` según Interfaces. Crea el `Comprobante` de prueba como lo haga posible la clase (constructor o fábrica existente; si no hay una usable sin Spring, haz la prueba con `@SpringBootTest @Transactional` y el `Escenario`).
- [ ] **Step 4: Run** la prueba nueva → PASS; luego el `./mvnw verify` de Global Constraints → todas las pruebas existentes PASS (Flyway aplica V18 en la base temporal).
- [ ] **Step 5: Commit** `V2: guarda el xml firmado y el cdr de cada comprobante`.

---

### Task 2: XML UBL 2.1 de factura, boleta y nota de crédito

**Files:**
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/XmlUbl.java`
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/MontoEnLetras.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/XmlUblTest.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/MontoEnLetrasTest.java`

**Interfaces:**
- Consumes: `DocumentoElectronico` (ya existe: emisor, tipo, serie, numero, fechaEmision, cliente, moneda, gravada, igv, total, lineas, referencia).
- Produces:
  - `static String XmlUbl.nombre(DocumentoElectronico doc)` → `RUC-TIPO-SERIE-NUMERO` con el número **sin ceros a la izquierda** (`20600000005-03-B001-4`); el `cbc:ID` del XML es `SERIE-NUMERO` con el mismo formato. (Formato usado por las librerías conocidas; se confirma en beta en Task 10.)
  - `static byte[] XmlUbl.generar(DocumentoElectronico doc)` → XML UTF-8 sin firmar: `Invoice` para 01 y 03, `CreditNote` para 07. Incluye `ext:UBLExtensions/ext:UBLExtension/ext:ExtensionContent` vacío (ahí va la firma) y `cac:Signature` con `cbc:ID` `SIGN-GRIFO` que apunta a `#SIGN-GRIFO`.
  - `static String MontoEnLetras.deSoles(BigDecimal monto)` → por ejemplo `"CIENTO VEINTE CON 50/100 SOLES"`.
- Valores fijos del spec (6.3): `UBLVersionID` 2.1, `CustomizationID` 2.0, `InvoiceTypeCode` 01/03 con `listID` 0101 (venta interna), moneda PEN, afectación IGV 10 (catálogo 07), tributo 1000 IGV/VAT (catálogo 05), unidad GLL/LTR/MTQ (viene en `Linea.unidad`), leyenda 1000 con el monto en letras (catálogo 52), documento del cliente con su código del catálogo 06 (`DocumentoCliente.codigoSunat()`), establecimiento del emisor `cac:AddressTypeCode` = `Emisor.codigoEstablecimiento`. Nota de crédito: `cac:DiscrepancyResponse` (`ResponseCode` = motivo, catálogo 09) y `cac:BillingReference` al comprobante referenciado.

- [ ] **Step 1: Write the failing tests** (XPath con espacios de nombres sobre el XML generado):
  - `MontoEnLetrasTest`: `deSoles(new BigDecimal("120.50"))` = `"CIENTO VEINTE CON 50/100 SOLES"`; `"1.00"` = `"UNO CON 00/100 SOLES"`; `"1001.05"` = `"MIL UNO CON 05/100 SOLES"`; `"21500.00"` = `"VEINTIUN MIL QUINIENTOS CON 00/100 SOLES"`.
  - `XmlUblTest.boletaTieneLosDatosDeSunat`: boleta B001-4, total 50.00 → raíz `Invoice`, `cbc:ID` = `B001-4`, `cbc:InvoiceTypeCode` = `03`, `cac:LegalMonetaryTotal/cbc:PayableAmount` = `50.00` con `currencyID="PEN"`, `cac:TaxTotal/cbc:TaxAmount` = IGV del documento, `cbc:Note[@languageLocaleID='1000']` = `CINCUENTA CON 00/100 SOLES`, la línea con `cbc:InvoicedQuantity/@unitCode` = `GLL`.
  - `XmlUblTest.facturaLlevaElRucDelCliente`: factura con RUC `20601234565` → `cac:AccountingCustomerParty//cbc:ID` = `20601234565` con `schemeID="6"`.
  - `XmlUblTest.notaDeCreditoReferenciaAlOriginal`: nota BC01-1 de B001-4 motivo `01` → raíz `CreditNote`, `cac:BillingReference//cbc:ID` = `B001-4`, `cac:DiscrepancyResponse/cbc:ResponseCode` = `01`.
  - `XmlUblTest.nombreSinCerosALaIzquierda`: `nombre(doc)` = `20600000005-03-B001-4`.
  - `XmlUblTest.totalesCuadranConElComprobante` (Review Focus 3): dos líneas (MTQ 7.351 m³ y GLL por importe 33.33) → la suma de `cbc:LineExtensionAmount` de las líneas = `LegalMonetaryTotal/cbc:LineExtensionAmount` = `gravada` del documento, y `PayableAmount` = `total` del documento.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest='XmlUblTest,MontoEnLetrasTest'` → FAIL (clases no existen).
- [ ] **Step 3: Implement** `XmlUbl` y `MontoEnLetras` en `facturacion/sunat` (DOM de `javax.xml.parsers` y salida con `Transformer`, UTF-8). Los montos por línea salen de `Linea` (gravada, igv, total, valorUnitario, precioUnitario); los totales, del documento, sin recalcular.
- [ ] **Step 4: Run** las pruebas → PASS.
- [ ] **Step 5: Commit** `V2: arma el xml ubl 2.1 de los comprobantes`.

---

### Task 3: Firma digital XMLDSig

**Files:**
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/FirmaXml.java`
- Create: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/CertificadoDePrueba.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/FirmaXmlTest.java`

**Interfaces:**
- Consumes: `XmlUbl.generar` (Task 2).
- Produces:
  - `static FirmaXml FirmaXml.desdeArchivo(Path p12, char[] clave) throws GeneralSecurityException, IOException` (PKCS#12, primer alias con clave privada).
  - `X509Certificate certificado()`.
  - `Firma firmar(byte[] xml)` con `record Firma(byte[] xml, String hash)`: firma enveloped dentro del primer `ext:ExtensionContent`, `ds:Signature` con `Id="SIGN-GRIFO"`, C14N inclusiva, RSA-SHA256, digest SHA-256, `Reference URI=""`, `KeyInfo` con el `X509Certificate`. `hash` = texto del `ds:DigestValue`.
  - Prueba: `static Path CertificadoDePrueba.generar(Path dir, String clave, int diasDeVigencia)` corre `keytool -genkeypair -alias grifo -keyalg RSA -keysize 2048 -storetype PKCS12 -dname "CN=GRIFO PRUEBA" -validity <dias> -keystore <dir>/prueba.p12 -storepass <clave> -keypass <clave>` (keytool desde `System.getProperty("java.home") + "/bin/keytool"`) y devuelve la ruta.

- [ ] **Step 1: Write the failing tests** (`@TempDir`):
  - `firmaVerificableConLaApiDeJava`: firmar el XML de una boleta → validar con `XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(...)` y `validate(...)` usando la clave pública del certificado → `true`.
  - `hashEsElDigestValue`: `firma.hash()` = texto de `//ds:DigestValue` del XML firmado, no vacío.
  - `laFirmaVaEnLaExtension`: `//ext:UBLExtensions/ext:UBLExtension/ext:ExtensionContent/ds:Signature/@Id` = `SIGN-GRIFO`.
  - `firmaValidaConCaracteresEspeciales` (Review Focus 2): cliente `Ñandú & Hijos <S.A.C.> "Lima"` → XML parsea, la firma valida y `cbc:RegistrationName` conserva el texto exacto.
  - `alterarElXmlRompeLaFirma`: cambiar `PayableAmount` en el XML firmado → `validate` = `false`.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=FirmaXmlTest` → FAIL.
- [ ] **Step 3: Implement** `FirmaXml` con `javax.xml.crypto.dsig` y `CertificadoDePrueba`.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `V2: firma digital de los comprobantes con el certificado de la empresa`.

---

### Task 4: Cliente SOAP de SUNAT y lectura del CDR

**Files:**
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/ClienteSunat.java`
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/Cdr.java`
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/FallaSunat.java`
- Create: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/SunatDePrueba.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/ClienteSunatTest.java`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/CdrTest.java`

**Interfaces:**
- Produces:
  - `ClienteSunat(URI servicio, URI consulta /* null = sin consulta */, String usuario, String clave, Duration conexion, Duration respuesta)`; `usuario` ya viene como `RUC + usuario SOL` (por ejemplo `20600000005MODDATOS`).
  - `byte[] enviar(String nombre, byte[] xmlFirmado) throws FallaSunat, IOException`: comprime `xmlFirmado` como `<nombre>.xml` dentro de `<nombre>.zip`, llama `sendBill(fileName, contentFile base64)` con WS-Security UsernameToken (`PasswordText`), devuelve el zip del CDR (`applicationResponse` decodificado).
  - `EstadoCdr consultarCdr(String ruc, String tipo, String serie, int numero) throws FallaSunat, IOException` con `record EstadoCdr(String codigo, String mensaje, byte[] cdr /* null si SUNAT no lo tiene */)`, por `getStatusCdr` (`rucComprobante`, `tipoComprobante`, `serieComprobante`, `numeroComprobante`). Lanza `IllegalStateException` si `consulta` es null.
  - `FallaSunat extends Exception` con `String codigo()` (los dígitos tras el último punto de `faultcode`, por ejemplo `soap-env:Client.2017` → `"2017"`; vacío si no hay) y el `faultstring` como mensaje.
  - Cuerpo que no es SOAP, HTTP sin fault, tiempo agotado → `IOException`.
  - `record Cdr(String codigo, String descripcion, List<String> notas)` con `static Cdr leer(byte[] zipCdr)`: lee el `ApplicationResponse` del zip (`cac:DocumentResponse/cac:Response/cbc:ResponseCode` y `cbc:Description`; `cbc:Note` del documento como `notas`).
  - Prueba: `SunatDePrueba` (servidor `com.sun.net.httpserver.HttpServer` en puerto libre) con `URI url()`, `void responderCdr(String codigo, String descripcion, List<String> notas)`, `void responderFalla(String faultcode, String faultstring)`, `void responderTexto(int estadoHttp, String cuerpo)`, `void demorar(Duration d)`, `List<String> pedidos()` (cuerpos SOAP recibidos), `int enviosDe(String nombreZip)`, `void close()`.

- [ ] **Step 1: Write the failing tests:**
  - `CdrTest.leeAceptado`: zip con `ResponseCode` 0 y `Description` "La Boleta numero B001-4, ha sido aceptada" → `codigo` `"0"`, `notas` vacía.
  - `CdrTest.leeObservaciones`: `ResponseCode` 0 y dos `cbc:Note` "4252 - ..." → `notas` de tamaño 2.
  - `ClienteSunatTest.envioArmaElZipYLaSeguridad`: `enviar("20600000005-03-B001-4", xml)` → en el pedido recibido: `fileName` = `20600000005-03-B001-4.zip`, `wsse:Username` = el usuario, el zip decodificado tiene una sola entrada `20600000005-03-B001-4.xml` con los mismos bytes; devuelve el CDR que respondió el servidor de prueba.
  - `ClienteSunatTest.faultDaElCodigo`: `responderFalla("soap-env:Client.2017", "El numero de RUC del receptor no es valido")` → `FallaSunat` con `codigo()` `"2017"` y ese mensaje.
  - `ClienteSunatTest.noSoapEsErrorTemporal` (Review Focus 1): `responderTexto(502, "<html>Mantenimiento</html>")` → `IOException`, no `FallaSunat`.
  - `ClienteSunatTest.tiempoAgotado`: `demorar(3s)` con `respuesta` = 500 ms → `IOException` en menos de 2 s.
  - `ClienteSunatTest.consultaDevuelveElCdr` y `sinConsultaLanza`.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest='ClienteSunatTest,CdrTest'` → FAIL.
- [ ] **Step 3: Implement** con `java.net.http.HttpClient` (`connectTimeout` = conexion; `timeout` por pedido = respuesta), sobre SOAP 1.1 armado como texto, y `java.util.zip`.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `V2: cliente del servicio web de sunat y lectura del cdr`.

---

### Task 5: Adaptador `ProveedorSunat` y su configuración

**Files:**
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/ConfiguracionSunat.java`
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/ProveedorSunat.java`
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/sunat/TextoQr.java`
- Modify: `api/src/main/resources/application.properties` (líneas nuevas debajo del bloque de facturación)
- Modify: `.gitignore` (líneas nuevas: `*.p12`, `*.pfx`)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/ProveedorSunatTest.java`

**Interfaces:**
- Consumes: `XmlUbl`, `FirmaXml`, `ClienteSunat`, `Cdr`, `FallaSunat` (Tasks 2–4), contrato de Task 1, `EmpresaRepository.unica()`.
- Produces:
  - `@ConfigurationProperties(prefix = "grifo.sunat") record ConfiguracionSunat(String url, String urlConsulta, String usuario, String clave, String certificado, String certificadoClave, Duration tiempoConexion, Duration tiempoRespuesta, int plazoFactura, int plazoBoleta)` con valores por defecto en el constructor compacto: 5 s, 20 s, 3, 7. Siempre se carga (también con el simulado), porque Task 7 usa los plazos.
  - `static String TextoQr.de(DocumentoElectronico doc, String hash)` → `RUC|TIPO|SERIE|NUMERO|IGV|TOTAL|AAAA-MM-DD|TIPODOC|NUMDOC|HASH|` (mismo formato que ya arma `PseSimulado`; `-` si no hay documento).
  - `@Component @ConditionalOnProperty(name = "grifo.facturacion.proveedor", havingValue = "sunat") class ProveedorSunat implements ProveedorElectronico`:
    - Al construirse intenta cargar el certificado. Si falla (vacío, archivo ausente, clave errada o vencido), registra una advertencia **sin la clave** y queda sin certificado: `faltaCertificado()` = `true`, y `firmar` lanza `IllegalStateException("Sin certificado digital: ...")`.
    - `firmaLocal()` = `true`. `firmar(doc)` = `Firmado(XmlUbl.nombre(doc), firma.xml(), firma.hash(), TextoQr.de(doc, firma.hash()))`. `enviar(doc)` = `enviarFirmado(doc, firmar(doc))`.
    - `enviarFirmado(doc, firmado)` traduce así:

      | Caso | `Respuesta` |
      |---|---|
      | CDR `codigo` 0 y sin notas | ACEPTADO (hash y qr del `firmado`, `cdr` = zip) |
      | CDR `codigo` 0 con notas | OBSERVADO (mensaje = notas unidas con "; ") |
      | CDR con `codigo` 2000–3999 | RECHAZADO (con `cdr`) |
      | `FallaSunat` 0100–0999 | ERROR_TEMPORAL |
      | `FallaSunat` 1033 (registrado previamente; se confirma en beta) | `Respuesta.enDuda(codigo, mensaje)` |
      | `FallaSunat` 1000–1999 (otras) o 2000–3999 | RECHAZADO con código y mensaje |
      | `FallaSunat` sin código numérico, `IOException`, cualquier `RuntimeException` | ERROR_TEMPORAL |

    - `consultar(tipo, serie, numero)`: con `urlConsulta` vacía → `Respuesta.noDisponible()`. Si SUNAT devuelve CDR → se traduce como arriba. Si no lo tiene → `NO_EXISTE`. Una falla → ERROR_TEMPORAL.
    - `venceCertificado()` = `notAfter` del certificado, en hora de Lima.
  - `application.properties`: `grifo.sunat.url`, `url-consulta`, `usuario`, `clave`, `certificado`, `certificado-clave` con las variables y valores de Global Constraints; además `grifo.sunat.tiempo-conexion=5s`, `tiempo-respuesta=20s`, `plazo-factura=3`, `plazo-boleta=7`. Comentario de una línea: los valores por defecto son los públicos del beta.

- [ ] **Step 1: Write the failing tests** (unitarias; `ProveedorSunat` construido a mano con un `ConfiguracionSunat` que apunta a `SunatDePrueba` y a `CertificadoDePrueba.generar`):
  - `aceptado`, `observadoConNotas`, `rechazoDelCdr`, `falla2017EsRechazo`, `falla0130EsTemporal`, `falla1033EsEnDuda`, `caidaDeRedEsTemporal`: cada caso de la tabla con `SunatDePrueba` → el `Resultado` esperado; en ACEPTADO, `hash()` = `firmado.hash()` y `cdr()` no nulo.
  - `enviaElMismoXmlFirmado`: `enviarFirmado(doc, firmado)` dos veces → los dos zips recibidos contienen bytes idénticos a `firmado.xml()`.
  - `consultaSinServicioEsNoDisponible`: `urlConsulta` vacía → `NO_DISPONIBLE`.
  - `sinCertificadoArrancaYNoFirma` (Review Focus 4): certificado vacío, ruta inexistente, clave equivocada y certificado de 0 días de vigencia (vencido) → el constructor no lanza, `faltaCertificado()` es `true` y `firmar` lanza `IllegalStateException` cuyo mensaje **no** contiene la clave.
  - `qrConElFormatoDeSunat`: `TextoQr.de(boleta, "H")` = `"20600000005|03|B001|4|7.63|50.00|2026-11-03|-|-|H|"` (con los montos y la fecha del documento de prueba).
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=ProveedorSunatTest` → FAIL.
- [ ] **Step 3: Implement** según Interfaces; configuración y `.gitignore`.
- [ ] **Step 4: Run** la prueba → PASS, y el `./mvnw verify` completo → PASS (con el simulado por defecto no cambia nada).
- [ ] **Step 5: Commit** `V2: adaptador sunat del emisor de comprobantes`.

---

### Task 6: Firma al vender, envío en segundo plano y comprobantes en duda

**Files:**
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/EmisorComprobantes.java`
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/venta/VentaController.java:51-53`
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/ComprobanteController.java:59-60,68`
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/EnvioSunatTest.java`

**Interfaces:**
- Consumes: contrato de Task 1, `ProveedorSunat` (Task 5), `SunatDePrueba` y `CertificadoDePrueba` (Tasks 3–4).
- Produces:
  - `public void EmisorComprobantes.programar(Long id)`. Si `proveedor.firmaLocal()` es `false`, llama a `intentar(id)` en el mismo hilo (como hoy). Si es `true`:
    1. firma ahora, en una transacción corta (ver `firmarSiFalta` abajo), capturando cualquier excepción;
    2. entrega `intentar(id)` al `TaskExecutor` de Spring Boot (`@Qualifier("applicationTaskExecutor")`) y vuelve sin esperar.
  - `firmarSiFalta(Long id)` (privado). Si el comprobante no tiene `ArchivoComprobante`: `proveedor.firmar(documento(c))`, guarda `ArchivoComprobante.de(...)` y llama `c.firmado(hash, qr)`.
  - En `intentar`, con `firmaLocal()`, el envío usa el `Firmado` guardado (se arma desde `ArchivoComprobante` más el hash y el qr del comprobante). Si no hay, primero `firmarSiFalta`; si la firma vuelve a fallar → ERROR_TEMPORAL con el mensaje.
  - `enviar(envio)`:
    - Si ya se había enviado: consulta primero. ACEPTADO, OBSERVADO, RECHAZADO o ERROR_TEMPORAL → se usa esa respuesta. `NO_DISPONIBLE` con el comprobante en duda → `Respuesta.enDuda(...)`, sin reenviar. `NO_EXISTE`, o `NO_DISPONIBLE` sin duda → envía (el mismo XML).
    - Si el envío responde `EN_DUDA`: consulta una vez. ACEPTADO, OBSERVADO o RECHAZADO → esa; si no → `EN_DUDA`.
  - `registrar`: si la respuesta trae `cdr`, `archivo.guardarCdr(...)`.
  - `VentaController` y `ComprobanteController` (nota de crédito y reintentar) llaman a `emisor.programar(id)` en lugar de `emisor.intentar(id)`.
  - El record `Envio` necesita saber si el comprobante está en duda (`c.enDuda()`).
- Prueba: clase **sin** `@Transactional`, `@SpringBootTest(properties = {"grifo.facturacion.proveedor=sunat", ...})`. Con `@DynamicPropertySource` apunta `grifo.sunat.url`/`url-consulta` a `SunatDePrueba` y `grifo.sunat.certificado`/`certificado-clave` a `CertificadoDePrueba` (generado en un `@TempDir` estático). Crea sus datos con `Escenario` y los borra al final. Usa una espera activa corta (hasta 5 s) para lo asíncrono.

- [ ] **Step 1: Write the failing tests** (`EnvioSunatTest`):
  - `laVentaNoEsperaASunat`: `SunatDePrueba.demorar(4s)` → `POST /api/v1/ventas` responde 201 en menos de 2 s, con el comprobante `PENDIENTE` y `hash` y `qr` no vacíos. Al terminar la demora, el comprobante queda `ACEPTADO` con el mismo `hash` y con CDR guardado.
  - `elTicketYSunatTienenElMismoXml`: los bytes del XML recibido por `SunatDePrueba` = `ArchivoComprobante.getXml()`, y el `DigestValue` = `hash` del comprobante.
  - `reintentoMandaElMismoXml`: la primera respuesta es `responderTexto(502, ...)` (queda en cola) y luego `responderCdr("0", ...)` → al llamar `emisor.procesarCola()` llegan dos `sendBill` con zips idénticos y el comprobante termina `ACEPTADO`.
  - `ventaSeRegistraAunqueLaFirmaFalle` (Review Focus 4): contexto con certificado inexistente (clase anidada o segunda clase con otras propiedades) → `POST /ventas` 201, comprobante `PENDIENTE` sin `hash`, sin `ArchivoComprobante`, y ningún `sendBill` recibido.
  - `enDudaSeResuelveConLaConsulta`: `sendBill` responde fault 1033 y `getStatusCdr` devuelve un CDR aceptado → `ACEPTADO`, `enDuda()` `false`, CDR guardado.
  - `enDudaSinConsultaNoReenvia`: `url-consulta` vacía y fault 1033 → queda `ENVIADO` con `en_duda_desde`; un `procesarCola()` posterior (con el `proximo_intento` vencido) no agrega `sendBill`.
  - `envioEnSegundoPlanoYColaNoDuplican` (Review Focus 5): con `demorar(2s)`, venta y en paralelo `emisor.procesarCola()` → `SunatDePrueba.enviosDe(nombre)` = 1.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=EnvioSunatTest` → FAIL.
- [ ] **Step 3: Implement** según Interfaces. El orden de los pasos de `EmisorComprobantes` (reclamar con `SKIP LOCKED`, enviar fuera de transacción, registrar) no cambia.
- [ ] **Step 4: Run** la prueba → PASS; luego `./mvnw verify` completo → PASS. Las pruebas existentes (`VentaControllerTest`, `ComprobanteControllerTest`, `ReporteControllerTest`) pasan sin cambios porque el simulado sigue siendo síncrono.
- [ ] **Step 5: Commit** `V2: firma al vender y envia a sunat en segundo plano`.

---

### Task 7: Descargas, resumen de envíos y búsqueda por número

**Files:**
- Create: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/dto/EnviosSunatDtos.java`
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/ComprobanteController.java` (tres métodos nuevos y un parámetro en `listar`)
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/ComprobanteService.java` (`envios`, `archivo`, parámetro `numero` en `listar`)
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/facturacion/ComprobanteRepository.java` (consultas nuevas si hacen falta)
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/comun/SeguridadConfig.java` (una regla nueva antes de `requestMatchers(HttpMethod.GET, CAJA)`, línea 127)
- Test: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/EnviosSunatTest.java`

**Interfaces:**
- Consumes: `ArchivoComprobanteRepository`, `ConfiguracionSunat` (plazos), `ProveedorElectronico.venceCertificado()`, `faltaCertificado()` y `firmaLocal()`.
- Produces:
  - `GET /api/v1/comprobantes/{id}/xml`: `application/xml`, `Content-Disposition: attachment; filename="<nombre>.xml"`. `GET /api/v1/comprobantes/{id}/cdr`: `application/zip`, `filename="R-<nombre>.zip"`. 404 si no hay archivo.
  - `GET /api/v1/comprobantes/envios?estacionId=` → `EnviosSunatResponse`.
  - Las tres rutas, solo ADMIN y DUENO: `.requestMatchers(HttpMethod.GET, "/api/v1/comprobantes/envios", "/api/v1/comprobantes/*/xml", "/api/v1/comprobantes/*/cdr").hasAnyRole(ADMIN, DUENO)`.
  - `GET /api/v1/comprobantes?numero=F001-312` (con o sin ceros: `F001-00000312`): busca por serie y número sin filtro de fecha.
  - `record EnviosSunatResponse(long enCola, OffsetDateTime colaDesde, long enDuda, long sinFirmar, List<PorVencer> vencenPronto, List<Rechazo> rechazadosRecientes, OffsetDateTime certificadoVence, boolean faltaCertificado)`.
  - `record PorVencer(Long id, String numeroCompleto, String tipoDescripcion, OffsetDateTime fechaEmision, OffsetDateTime venceEn, String estado)`.
  - `record Rechazo(Long id, String numeroCompleto, OffsetDateTime fechaEmision, String codigo, String mensaje)`.
  - `public EnviosSunatResponse ComprobanteService.envios(Short estacionId)`:
    - `vencenPronto`: en cola o RECHAZADO con `venceEn - ahora < 24 h`. `venceEn` sigue la regla de plazos de Global Constraints; el plazo de una nota (07) es el de su referencia.
    - `rechazadosRecientes`: los RECHAZADO de los últimos 7 días.
    - `sinFirmar`: en cola y sin `ArchivoComprobante`, solo si `firmaLocal()`; si no, 0.
    - `enDuda`: con `en_duda_desde` no nulo.

- [ ] **Step 1: Write the failing tests** (`@SpringBootTest @AutoConfigureMockMvc @Transactional` con `Escenario`, simulado por defecto; los archivos y estados se preparan con `JdbcTemplate`):
  - `adminDescargaXmlYCdr`: con un `comprobante_archivo` insertado → 200, cuerpo = bytes guardados, `Content-Disposition` con el nombre; sin archivo → 404.
  - `operadorNoDescarga`: token de operador → 403 en `/xml`, `/cdr` y `/envios`.
  - `envioResumeColaDudaYPlazos`:
    - con una factura `PENDIENTE` emitida hace 2 días y 1 hora, una boleta `PENDIENTE` de hoy, una `RECHAZADO` de ayer con código 2017 y una `ENVIADO` con `en_duda_desde`;
    - resultado: `enCola` = 3, `enDuda` = 1, `vencenPronto` contiene solo la factura, `rechazadosRecientes` contiene la de 2017 con su mensaje, `sinFirmar` = 0 y `faltaCertificado` `false`.
  - `buscaPorNumero`: `?numero=F001-312` y `?numero=F001-00000312` devuelven el mismo comprobante; un número que no existe → lista vacía.
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=EnviosSunatTest` → FAIL.
- [ ] **Step 3: Implement** según Interfaces. `ComprobanteResponse.enlaceXml` y `enlaceCdr` deben quedar con `/api/v1/comprobantes/{id}/xml` y `/cdr` cuando existe el archivo: se llenan al registrar la respuesta en `Comprobante.registrar` desde `EmisorComprobantes`, o al armar la respuesta; elige el punto que no cambie las líneas del simulado.
- [ ] **Step 4: Run** → PASS, y `./mvnw verify` → PASS.
- [ ] **Step 5: Commit** `V2: descargas del xml y cdr y resumen de envios a sunat`.

---

### Task 8: Alertas nuevas en el monitoreo

**Files:**
- Modify: `api/src/main/java/pe/edu/tecsup/grifo/monitoreo/MonitoreoService.java:47` (30 → 60 minutos), `:148` (texto) y líneas nuevas después de `:149`
- Test: la clase de pruebas existente del monitoreo en `api/src/test/java/pe/edu/tecsup/grifo/monitoreo/` (agregar métodos, sin cambiar los existentes salvo la que verifique el texto "más de 30 minutos", si existe)

**Interfaces:**
- Consumes: `ComprobanteService.envios(Short estacionId)` (Task 7).
- Produces, en la lista `alertas` de cada estación:
  - `"{n} comprobante(s) sin enviar a SUNAT desde hace más de 1 hora"` (reemplaza el de 30 minutos).
  - `"{n} comprobante(s) vencen su plazo de envío a SUNAT en menos de 24 horas"`.
  - `"{n} comprobante(s) en duda ante SUNAT: no se pudo confirmar si llegaron"`.
  - `"{n} comprobante(s) sin firmar: revisa el certificado digital"`.
  - `"El certificado digital vence en {d} día(s)"` si vence en 30 días o menos.
  - `"No hay certificado digital válido: los comprobantes no se pueden firmar"` si `faltaCertificado`.

- [ ] **Step 1: Write the failing tests:** con datos preparados como en Task 7, `GET /api/v1/monitoreo/...` (el endpoint que ya usa la prueba existente) contiene la alerta de plazo y la de duda. La cola de 40 minutos ya no alerta y la de 61 minutos sí, con el texto nuevo.
- [ ] **Step 2: Run** la clase de pruebas del monitoreo → FAIL.
- [ ] **Step 3: Implement** con una sola llamada a `envios(id)` por estación.
- [ ] **Step 4: Run** → PASS; `./mvnw verify` → PASS.
- [ ] **Step 5: Commit** `V2: alertas de plazo, duda y certificado de los envios a sunat`.

---

### Task 9: Consulta `envios_sunat` en el chat de IA

**Files:**
- Modify: `ia/asistente/herramientas.py` (función y registro nuevos al final, antes de `HERRAMIENTAS`)
- Modify: `ia/asistente/modelo.py` (propiedad `comprobante` en el esquema, regex del número y rama en `elegir_por_palabras`)
- Modify: `ia/asistente/app.py` (una rama nueva en el despacho)
- Modify: `ia/asistente/prompts/elegir.md` (líneas nuevas)
- Create: `ia/pruebas/test_envios_sunat.py`

**Interfaces:**
- Consumes: `GET /api/v1/comprobantes/envios` y `GET /api/v1/comprobantes?numero=` (Task 7).
- Produces:
  - `def envios_sunat(cliente: ClienteGrifo, per: Periodo, comprobante: str | None = None) -> Resultado`:
    - **Con número:** el estado de ese comprobante (número, tipo, fecha y hora, estado, código y mensaje de SUNAT). Si no existe: `"No encontré el comprobante {numero}."` con `solo_plantilla=True`.
    - **Sin número:** hechos `en_cola`, `cola_desde`, `en_duda`, `sin_firmar`, `vencen_pronto` (número, vence), `rechazados_recientes` (número, código, mensaje), `certificado_vence`, `falta_certificado`.
    - **Plantilla sin pendientes:** `"Todos los comprobantes están enviados a SUNAT."`.
    - Fechas formateadas con `formato`.
  - `HERRAMIENTAS_COMPROBANTE = {"envios_sunat": envios_sunat}`. `herramientas_de(rol)` la incluye para ADMIN y DUENO.
  - `modelo.py`:
    - `ESQUEMA_ELECCION` agrega `"comprobante": {"type": ["string", "null"]}` (requerido, como `trabajador`), y el `enum` de herramienta incluye `*HERRAMIENTAS_COMPROBANTE`.
    - `COMPROBANTE = re.compile(r"\b([fb][a-z0-9]{3})\s*-\s*0*(\d{1,8})\b")` normaliza a `"F001-312"`.
    - En `elegir_por_palabras`, después del bloque de ADMIN y antes de merma: si hay número o la pregunta habla de SUNAT (`sunat|comprobantes? (sin enviar|en cola|en duda|rechazad)|plazo de env|certificado digital`) → `{"herramienta": "envios_sunat", "periodo": periodo, "fecha": None, "comprobante": numero, "por": "palabras"}` (más `"trabajador": None` para ADMIN).
  - `app.py`: `elif nombre in HERRAMIENTAS_COMPROBANTE: resultado = disponibles[nombre](cliente, per, eleccion.get("comprobante"))`.
  - `elegir.md`: la consulta `"envios_sunat"` (envíos de comprobantes a SUNAT: en cola, en duda, por vencer, rechazados, certificado; o el estado de un comprobante por su número) y la instrucción de poner en `"comprobante"` el número si la pregunta lo trae, si no `null`.
  - Los textos `FUERA_DE_ALCANCE` no se tocan.
  - `web/` no se toca: el pie del chat mostrará "Respuesta armada con los datos del sistema" sin el nombre de la consulta. Agregar `"envios_sunat"` al diccionario `CONSULTAS_DEL_ASISTENTE` de `web/tablero/views.py` es un cambio fuera de este plan; se le ofrece al usuario al final.

- [ ] **Step 1: Write the failing tests** (`test_envios_sunat.py`, con `httpx.MockTransport` como `test_ventas_operador.py`):
  - `test_resumen_con_pendientes`: el endpoint simulado con 3 en cola, 1 en duda y 1 por vencer → la plantilla menciona `3`, `1` y el número por vencer; los hechos traen `rechazados_recientes` con el código `2017`.
  - `test_todo_enviado`: todo en cero → `"Todos los comprobantes están enviados a SUNAT."`.
  - `test_por_numero`: `envios_sunat(cliente, per, "F001-312")` llama a `/api/v1/comprobantes` con `numero=F001-312` y la plantilla trae el estado y el mensaje de SUNAT. Si no hay resultados → `"No encontré el comprobante F001-312."`.
  - `test_palabras_toman_el_numero`: `elegir_por_palabras("¿por qué rechazaron la f001-00000312?", "DUENO")` → `("envios_sunat", "F001-312")`. `"¿hay comprobantes sin enviar a sunat?"` con ADMIN → `envios_sunat`. `"ingresos rechazados por sesión doble"` con ADMIN sigue siendo `anomalias`, y `"¿cuánto se vendió hoy?"` sigue siendo `ventas`.
  - `test_ambos_roles_la_tienen`: `envios_sunat` está en `esquema_de_eleccion("DUENO")` y en `esquema_de_eleccion("ADMIN")`.
  - `test_servicio_verifica_cifras`: con `modelo.redactar` simulado que inventa `"5 en cola"` → `origen` = `plantilla`.
- [ ] **Step 2: Run** `cd ia && .venv/bin/python -m unittest pruebas.test_envios_sunat` → FAIL.
- [ ] **Step 3: Implement** según Interfaces.
- [ ] **Step 4: Run** todas las pruebas de `ia/` → PASS (las 49 existentes más las nuevas).
- [ ] **Step 5: Commit** `V2: el asistente informa los envios a sunat`.

---

### Task 10: Documentación, prueba contra el beta real y verificación local de punta a punta

**Files:**
- Modify: `docs/v2/backend.md` (4.4: adaptador sunat, firma al vender, en duda, plazos, variables y comando `keytool`; 4.8: alertas nuevas; 4.12: consulta `envios_sunat`; 7: quitar "adaptador del PSE real" de pendientes y agregar resumen diario y la consulta en beta)
- Create: `api/src/test/java/pe/edu/tecsup/grifo/facturacion/sunat/SunatBetaManualTest.java`

**Interfaces:**
- Consumes: `ProveedorSunat` (Task 5), `CertificadoDePrueba` (Task 3).
- Produces: `SunatBetaManualTest`, con `@EnabledIfEnvironmentVariable(named = "GRIFO_SUNAT_BETA", matches = "1")`. Envía al beta real una factura (cliente RUC `20601234565`), una boleta y una nota de crédito de la boleta, con el RUC de emisor `20600000005` (el de la empresa local) y el certificado de prueba. Afirma ACEPTADO u OBSERVADO en las tres e imprime código y descripción de cada CDR.

- [ ] **Step 1: Escribe `SunatBetaManualTest`** y córrelo:
  `GRIFO_SUNAT_BETA=1 ./mvnw -q test -Dtest=SunatBetaManualTest`
  - Esperado: los tres aceptados u observados.
  - Si el beta rechaza el formato del número (Task 2), el algoritmo de firma o el código 1033, corrige la tarea dueña, repite su prueba y anota el hallazgo en `docs/v2/backend.md` 4.4.
  - Prueba también un reenvío idéntico de la boleta y anota cómo responde el beta.
- [ ] **Step 2: Corre la suite completa** con `./mvnw verify` → PASS (`SunatBetaManualTest` aparece como omitida) y la de `ia/` → PASS.
- [ ] **Step 3: Actualiza `docs/v2/backend.md`** en los puntos listados, con los hallazgos del beta.
- [ ] **Step 4: Verificación local de punta a punta:**
  1. Respalda la base local en el scratchpad (`docker exec grifo2_db pg_dump -U grifo -Fc grifo_v2 > <scratchpad>/grifo_v2_antes_V18.dump`).
  2. Genera un certificado de prueba fuera del repositorio.
  3. Arranca la API desde una copia del jar en el scratchpad con `GRIFO_PSE=sunat`, `GRIFO_SUNAT_CERTIFICADO` y `GRIFO_SUNAT_CERTIFICADO_CLAVE`.
  4. El usuario hace una venta en la terminal local. Verifica con la API:
     - el ticket sale con hash y QR al instante;
     - el comprobante pasa a `ACEPTADO` en segundos;
     - `/xml` y `/cdr` descargan;
     - `/envios` está en cero;
     - el chat (plantillas, sin Ollama) responde "¿hay comprobantes sin enviar a sunat?".
- [ ] **Step 5: Commit** `V2: documenta el emisor sunat y su prueba contra el beta`. **No hagas push.**
