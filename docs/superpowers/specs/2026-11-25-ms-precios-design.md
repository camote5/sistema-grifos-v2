# ms-precios: servicio de precios de combustible

**Fecha:** 25/11/26

## Intención

Los precios de combustible dejan de ser un dato que el administrador escribe a mano en la API. Pasan a
un **servicio aparte, `ms-precios`**, que los **calcula solo y en todo momento** con fuentes públicas
gratuitas, los **revisa automáticamente** y los **publica al instante** para cada sede.

Por qué (palabras del usuario, 25/11/26):

- «sin importar que este funcionando o no 1 u otra sede los precios siempre se actualizaran para no
  perder ventas en las otras sedes».
- «se debe actualizar en todo momento en tiempo real, de esta manera trabajan las estaciones de servicio
  en produccion»; con «un revisor interno [...] que funcione igual de rapido o mas eficiente».
- En producción, el precio está automatizado o lo decide alguien por encima del administrador de sede:
  **el administrador de una sede no toca precios.**

Es el primer paso de la visión de `arquitectura para precios.pdf` (documento del usuario, 25/11/26). Ese
documento es una idea a mayor escala; **no se implementa entero** (ver No-metas).

## Metas

1. Un servicio **`ms-precios`** (carpeta `precios/`, Spring Boot 4.2, Java 25) con **su propia base de
   datos**. Es el **único que escribe precios**.
2. Recolecta datos de **fuentes gratuitas** probadas el 25/11/26:

   | Fuente | Para qué | Cómo |
   |---|---|---|
   | Petroperú, lista de precios en plantas | **Costo**: precio mayorista con impuestos por planta | Página `https://www.petroperu.com.pe/productos/lista-de-precios-en-nuestras-plantas/` → PDF más reciente (`/Storage/tbl_listas_de_precio/...pdf`). Sale una lista cada ~4 días (COMB-84-2026 el 25/11/26) |
   | SUNAT (vía `api.apis.net.pe/v1/tipo-cambio-sunat`) | Tipo de cambio del día (señal) | JSON `{compra, venta, fecha}` |
   | BCRP (`estadisticas.bcrp.gob.pe/estadisticas/series/api/PD04637PD-PD04638PD/json`) | Respaldo del tipo de cambio | JSON; valores `n.d.` los días sin dato |
   | open.er-api.com (`/v6/latest/USD`) | Segundo respaldo del tipo de cambio | JSON `rates.PEN` |
   | OilPriceAPI (`/v1/demo/prices` sin clave; con clave gratuita, 50 consultas al día) | Brent y WTI (señal) | JSON |

3. **Calcula** el precio de cada sede y combustible: `precio de su planta + flete + margen`, redondeado.
4. Un **revisor automático** con reglas fijas (milisegundos, sin IA) decide si el precio calculado se
   publica o queda **retenido**, con el motivo.
5. **Publica** al instante: avisa a la API, que copia el precio a su base y lo hace llegar a las
   terminales con el aviso en vivo que ya existe. Si `ms-precios` cae, **la API vende con su copia**.
6. La API pasa a tener **precio por sede**: cada venta toma el precio de la sede de su terminal.

## No-metas (esta etapa)

- Kafka, RabbitMQ u otro gestor de eventos (decisión del usuario, 25/11/26). Sí se deja una **bandeja de
  salida** (tabla de eventos) para conectar uno después sin rediseñar.
- Motor de precios con IA, datos de mercado o de la competencia. Facilito (OSINERGMIN) tiene reCAPTCHA:
  no se consulta automáticamente. Los datos abiertos de OSINERGMIN son mensuales y anonimizados.
- Nivel de **zona** de precios: solo hay base de la planta + parámetros por sede.
- Pantallas: ni panel React ni Kotlin en esta etapa. Los parámetros se manejan por la API REST de
  `ms-precios` (con el token del dueño).
- El trabajo **multisede** (un administrador por sede, trabajadores y clientes por sede): es otro trabajo,
  posterior. Aquí la API solo aprende a tener precio por sede.
- Clúster HA (Patroni, HAProxy). `ms-precios` queda listo para correr con 2 réplicas, pero la demo usa 1.

## Anti-metas (sería un fracaso aunque funcione)

- **Que una falla de `ms-precios` o de una fuente frene una venta.** La API nunca llama a `ms-precios` en
  medio de una venta.
- **Publicar un precio absurdo** por un PDF mal leído o una fuente caída. Ante la duda, se retiene y sigue
  el precio anterior.
- Que el administrador de una sede pueda cambiar precios.
- Que dos servicios escriban la misma tabla de precios.

## Restricciones

- Stack: Spring Boot 4.2, Java 25, PostgreSQL 17, Flyway, Maven Wrapper. Mismas reglas de código que
  `api/` (`docs/estandar-codigo.md`): `BigDecimal`, sin credenciales en el código, mensajes en español.
- **Cambio de regla:** `AGENTS.md` dice hoy que `api/` es lo único que escribe en la base. Desde esta
  etapa, **`ms-precios` escribe en su propia base** (`grifo_precios`), nunca en la de la API. Se actualiza
  `AGENTS.md` y `docs/arquitectura.md`.
- Las migraciones de `ms-precios` viven en `precios/src/main/resources/db/migration/` (su base es suya);
  las de la API siguen en `datos/migraciones/`.
- Las pruebas no dependen de internet: cada fuente tiene un archivo guardado (el PDF COMB-84-2026, la
  página de la lista, el JSON de SUNAT, BCRP, er-api y OilPriceAPI) y un servidor HTTP falso.
- Pruebas contra una base temporal vacía, nunca la de desarrollo (`CLAUDE.local.md`).

## Enfoques considerados

| Enfoque | A favor | En contra |
|---|---|---|
| **A. Servicio aparte con su propia base** (elegido) | Si cae, la API vende con su copia; si cae la API, los precios se siguen calculando. Es el camino hacia las celdas por sede del documento | Un servicio más que desplegar y vigilar; comunicación entre servicios |
| B. Módulo dentro de la API | Lo más rápido, sin infraestructura nueva | No aísla nada: leer un PDF o una fuente lenta corre en el proceso que cobra |
| C. Servicio aparte que escribe en la base de la API | No hay que copiar precios | Dos escritores en la misma base; una migración de uno puede botar al otro |

El usuario eligió **A** el 25/11/26.

## Decisiones del usuario

- Servicio aparte, enfoque A.
- El precio se publica **solo y al instante**, sin aprobación humana, tras pasar un revisor automático.
- Sin Kafka por ahora.
- Precio basado en el **costo** (lista de Petroperú + flete + margen): no hay fuente gratuita y legal de
  precios de la competencia.
- **Margen, flete y límites los fija el dueño** (rol `DUENO`), de forma central. El administrador de sede
  no toca precios.

## Diseño

### 1. Piezas

```
Fuentes ──► Recolectores ──► Calculador ──► Revisor ──► Publicador ──► bandeja de salida ──► Notificador ──► API
                                                                                                  ▲
                                                               API: cada 30 s pide lo nuevo ──────┘
```

| Pieza | Qué hace |
|---|---|
| **Recolector Petroperú** | Cada 30 min (y al arrancar) lee la página de listas, toma el PDF más reciente; si su URL ya se procesó, no hace nada. Si es nuevo, lo descarga, lo lee y guarda **todas** sus tablas |
| **Recolectores de señales** | Tipo de cambio (SUNAT → BCRP → er-api, el primero que responda) cada 2 h; Brent cada 30 min. Se guardan como señales; **el cálculo v1 no las usa** (quedan para el revisor futuro y la analítica) |
| **Calculador** | Al llegar una lista nueva o cambiar un parámetro, calcula cada sede × combustible en modo automático |
| **Revisor** | Aplica las reglas (sección 4). Resultado: `APROBADO` o `RETENIDO` con motivo |
| **Publicador** | Graba el precio aprobado como vigente (con versión global correlativa) y deja un evento en la bandeja de salida, en la misma transacción |
| **Notificador** | Envía cada evento pendiente a la API (`POST` interno); reintenta con espera creciente; marca enviado |

### 2. Lector del PDF de Petroperú

El formato tiene **varias tablas**: la página 1 (gasolinas, GLP en S/ por kg, diésel, petróleos
industriales, y un bloque «Ley de promoción de la inversión en la Amazonía»), la adenda 1 «USO INTERNO»
(Diésel B5 UV S-50, Diésel B5 S-50, Gasohol Premium, Gasohol Regular) y la adenda 2 (combustibles para
generación eléctrica). `pdftotext -layout` desalinea columnas, así que se lee **por posición**:

- Apache PDFBox 3: se toman las palabras con su posición (x, y) por página.
- Una **tabla** empieza en una fila que contiene `PLANTAS` y termina en la fila `IMPUESTOS APLICADOS`.
- Los **encabezados de columna** son las palabras sobre la fila `PLANTAS` (hasta el título de la tabla),
  agrupadas por columna según su rango x; el nombre de la columna es la unión de sus palabras de arriba
  abajo (`DIESEL B5 UV S-50`, `GASOHOL REGULAR`, `GLP SOLES/KG`).
- Cada fila de planta: cada valor numérico se asigna a la columna cuyo rango x se superpone más con el
  del valor.
- Del encabezado se leen el número de lista (`COMB-84-2026`) y la vigencia (`VIGENCIA A PARTIR DEL
  25.11.2026`, a las 00:00 de Lima).
- Si no se encuentra ninguna tabla, o falta el número o la vigencia, la lista se marca **ilegible** y no
  se calcula nada (anti-meta: nada absurdo).

Resultado: filas `(lista, tabla, planta, columna, valor)`. Valores esperados del archivo guardado
COMB-84-2026 (para las pruebas):

| Tabla | Planta | Columna | Valor |
|---|---|---|---|
| Página 1 | CALLAO | GLP (S/ por kg) | 2.9500 |
| Página 1 | CALLAO | Gasolina Premium | 15.3353 |
| Página 1 | CALLAO | Gasolina Regular | 14.8217 |
| Página 1 | TALARA | GLP (S/ por kg) | 3.6462 |
| Adenda 1 | CALLAO | Diésel B5 UV S-50 | 20.1072 |
| Adenda 1 | CALLAO | Gasohol Premium | 16.3458 |
| Adenda 1 | CALLAO | Gasohol Regular | 15.6293 |
| Adenda 1 | CONCHAN | Gasohol Regular | 15.6293 |

La prueba fija los valores; la implementación decide cómo nombrar columnas siempre que el emparejamiento
(sección 3) los encuentre.

### 3. Qué columna es cada combustible

No se adivina: es un **parámetro** (`fuente_producto`) que el dueño puede cambiar si Petroperú cambia el
formato. Valores iniciales (los que vende un grifo de Lima):

| Combustible de la API | Código | Tabla y columna de la lista | Unidad de la lista |
|---|---|---|---|
| GLP | `001` | Página 1, `GLP` | S/ por kg → se convierte a galón |
| Regular | `002` | Adenda 1, `GASOHOL REGULAR` | S/ por galón |
| Premium | `003` | Adenda 1, `GASOHOL PREMIUM` | S/ por galón |
| GNV | `004` | — (no está en la lista) | **Manual** |
| Diésel B5 | `005` | Adenda 1, `DIESEL B5 UV S-50` | S/ por galón |

El emparejamiento busca la columna por **contener todas las palabras** del parámetro (sin tildes, sin
importar mayúsculas), dentro de la tabla indicada (`PAGINA_1`, `ADENDA_1`, `ADENDA_2`, `AMAZONIA`).

GLP: `precio por galón = precio por kg × kg por galón`. Parámetro `kg_por_galon`, valor inicial **2.0400**
(densidad del GLP ≈ 0,54 kg/L × 3,785 L). **Para confirmar con el usuario** antes de producción.

### 4. Cálculo y revisor

Por sede (`E01`, `E02`, …) y combustible en modo `AUTOMATICO`:

```
costo   = valor de la lista en la planta de la sede (convertido a galón)
precio  = redondear(costo + flete + margen, a "redondeo", hacia arriba)
```

- `flete` y `margen` en S/ por galón **con IGV incluido** (lo que paga el cliente).
- `redondeo`: 0.01 (inicial) o 0.10.
- Modo `MANUAL` (GNV): el precio lo fija el dueño por la API de `ms-precios`; el calculador no lo toca.

**Revisor** (cada regla con su parámetro por sede y combustible; si una falla, `RETENIDO` con su motivo):

| Regla | Parámetro (inicial) | Retiene si… |
|---|---|---|
| Piso | `margen_minimo` (S/ 0.30) | `precio < costo + flete + margen_minimo` |
| Cambio por publicación | `max_cambio` (S/ 1.00) | `|precio − vigente| > max_cambio` |
| Cambio en el día | `max_cambio_dia` (S/ 1.50) | la suma de los valores absolutos de los cambios publicados hoy (día de Lima) más el de este supera el límite |
| Salto de la lista | `max_salto_lista` (12 %) | el costo cambió más de ese % respecto de la lista anterior |
| Dato presente | — | la columna no tiene valor para la planta de la sede |

El primer precio de una sede (sin vigente) solo pasa por Piso y Dato presente.

Un precio `RETENIDO` no se publica: sigue el vigente. El dueño puede **forzarlo**
(`POST /api/v1/calculos/{id}/forzar` con motivo): se publica con origen `FORZADO`. Los precios manuales
pasan solo por la regla Piso si tienen costo; el GNV no tiene costo, así que se publica tal cual.

**Vigencia:** el precio calculado de una lista se publica a la hora de vigencia de la lista (`VIGENCIA A
PARTIR DEL dd.mm.aaaa` → 00:00 de Lima de ese día). Si esa hora ya pasó, al instante. Un precio calculado
por cambio de parámetro se publica al instante.

### 5. Datos de `ms-precios` (base `grifo_precios`)

| Tabla | Columnas clave |
|---|---|
| `sede` | `codigo` (E01; igual al código de estación de la API), `nombre`, `planta` (CALLAO), `activa` |
| `producto` | `codigo` (igual al de la API: 001…005), `nombre`, `modo` (`AUTOMATICO`/`MANUAL`) |
| `fuente_producto` | `producto`, `tabla`, `columna`, `unidad` (`GAL`/`KG`) |
| `parametro` | `sede`, `producto`, `flete`, `margen`, `margen_minimo`, `redondeo`, `max_cambio`, `max_cambio_dia`, `max_salto_lista`, `actualizado_por`, `actualizado_en` |
| `ajuste` | `clave` (`kg_por_galon`), `valor` |
| `lista_petroperu` | `numero` (COMB-84-2026), `url`, `vigente_desde`, `huella` (SHA-256 del PDF), `estado` (`LEIDA`/`ILEGIBLE`), `leida_en` |
| `valor_lista` | `lista`, `tabla`, `planta`, `columna`, `valor` numeric(10,4) |
| `senal` | `tipo` (`TC_COMPRA`, `TC_VENTA`, `BRENT`, `WTI`), `valor`, `fuente`, `fecha_dato`, `leida_en` |
| `calculo` | `sede`, `producto`, `lista`, `costo`, `precio`, `resultado` (`APROBADO`/`RETENIDO`/`FORZADO`), `motivo`, `vigente_desde`, `creado_en` |
| `precio_publicado` | `sede`, `producto`, `precio` numeric(10,2), `version` (global, correlativa), `vigente_desde`, `origen` (`AUTOMATICO`/`MANUAL`/`FORZADO`), `calculo`, `publicado_por` |
| `evento_salida` | `version`, `tipo` (`PRECIO_PUBLICADO`), `datos` jsonb, `creado_en`, `enviado_en`, `intentos` |

El precio vigente de una sede y combustible es el `precio_publicado` de mayor `version` con
`vigente_desde ≤ ahora`.

### 6. API REST de `ms-precios` (puerto 8082)

Autenticación: los tokens de usuario los emite la API (RS256); `ms-precios` los verifica con el JWKS de la
API (`GRIFO_JWKS_URL`), igual que la analítica. Entre servicios: cabecera `X-Grifo-Servicio` con una clave
compartida (`GRIFO_PRECIOS_CLAVE_SERVICIO`), comparada en tiempo constante.

| Método y ruta | Quién | Qué |
|---|---|---|
| `GET /api/v1/precios/vigentes?desdeVersion=N` | Servicio (API) | Precios vigentes de todas las sedes con versión > N, y la versión actual. Sin `desdeVersion`, todos |
| `GET /api/v1/precios/vigentes?sede=E01` | DUENO, ADMIN | Vigentes de una sede |
| `GET /api/v1/calculos?sede=&resultado=` | DUENO, ADMIN | Historial de cálculos con motivo |
| `POST /api/v1/calculos/{id}/forzar` | DUENO | Publica un retenido (motivo obligatorio) |
| `GET /api/v1/parametros`, `PUT /api/v1/parametros/{sede}/{producto}` | DUENO | Ver y cambiar flete, margen y límites |
| `POST /api/v1/precios/manual` | DUENO | Precio manual (GNV) de una sede |
| `GET/POST/PUT /api/v1/sedes` | DUENO | Sedes y su planta |
| `GET /api/v1/fuentes` | DUENO, ADMIN | Última lista leída, señales y su antigüedad |
| `POST /api/v1/fuentes/petroperu/revisar` | DUENO | Revisar la lista ya (sin esperar 30 min) |
| `GET /actuator/health/readiness` | Público interno | Para el balanceador y el compose |

Errores en RFC 9457, como la API.

### 7. Cambios en la API (`api/`)

- **Migración `V29__precio_por_sede.sql`**: `precio_producto` gana `estacion_id` (NULL = precio de toda la
  empresa, el de hoy) y `version_precios` (bigint, la versión de `ms-precios`, NULL si fue manual). Índice
  por (producto, estación, vigente_desde). Un usuario técnico `servicio.precios` (rol `REPORTES`, inactivo,
  sin clave usable) para `registrado_por`.
- **Precio de una venta:** el de la estación de la terminal; si no hay, el de toda la empresa (compatible
  con hoy). Se aplica en la cotización, en la venta y en la lista de productos que ve la terminal.
- **Sincronizador** (activo solo si `GRIFO_PRECIOS_URL` está definida):
  - cada 30 s y al recibir el aviso, pide `GET /precios/vigentes?desdeVersion=<última aplicada>`;
  - por cada precio nuevo: busca la estación por código y el producto por código; cierra el vigente
    anterior de esa estación y producto, inserta el nuevo y dispara el **aviso en vivo de precio** que ya
    usan las terminales;
  - guarda la última versión aplicada; si `ms-precios` no responde, registra un aviso y sigue (nunca frena
    ventas).
- **Aviso interno:** `POST /api/v1/interno/precios/aviso` con `X-Grifo-Servicio`; solo dispara el
  sincronizador. nginx **bloquea** `/api/v1/interno/` hacia internet.
- **Cambio manual de precio** (`PUT /api/v1/productos/{id}/precio`): con `GRIFO_PRECIOS_URL` definida
  responde 409 «Los precios los publica ms-precios». Sin ella (desarrollo, pruebas), sigue como hoy.

### 8. Despliegue de la demo (`/proyectos/despliegue`, fuera del repo)

- Servicio `precios` en `compose.yml`: imagen construida desde `codigo/precios`, redes `datos` (base),
  `interna` (API) y `salida` (internet para las fuentes). Sin puertos publicados ni ruta en nginx.
- Base `grifo_precios` con su propio usuario, creada por un script (`scripts/base-precios.sh`) como la de
  la analítica.
- La API recibe `GRIFO_PRECIOS_URL=http://precios:8082` y la clave de servicio.
- nginx: `location /api/v1/interno/ { return 404; }`.
- `autodesplegar.sh`: `precios` entra a construir, respaldar y volver atrás.
- Carga inicial: sedes E01 y E02 (planta CALLAO), productos, `fuente_producto`, parámetros iniciales
  (flete S/ 0.20, margen S/ 1.50), con un script de semilla por la API de `ms-precios`.

### 9. Calidad

- Pruebas: unitarias del lector del PDF (con el archivo COMB-84-2026), del calculador y del revisor
  (cada regla); de integración con PostgreSQL temporal y servidores HTTP falsos para las fuentes y la API.
- CI: `.github/workflows/precios.yml` (Java 25, PostgreSQL de servicio), como `api.yml`.
- Documentación: `precios/README.md`, `precios/AGENTS.md`, `docs/v2/backend.md` (sección nueva),
  `docs/arquitectura.md`, `AGENTS.md`.

## Qué queda al criterio de quien construya

- Nombres internos de clases y paquetes (`pe.edu.tecsup.grifo.precios.*`).
- Cómo agrupar columnas del PDF, siempre que pasen las pruebas de la sección 2.
- Biblioteca HTTP (RestClient de Spring) y planificador (`@Scheduled`).
- Formato exacto de los mensajes de motivo del revisor, en español y claros.

## Decisiones mías (para revisar)

- Precio con **costo de la planta CALLAO** para las dos sedes de Lima.
- Valores iniciales: flete S/ 0.20, margen S/ 1.50, margen mínimo S/ 0.30, cambio máximo S/ 1.00 por
  publicación y S/ 1.50 por día, salto de lista 12 %, redondeo 0.01, GLP 2.04 kg por galón.
- Columnas de Lima: Gasohol Regular y Premium y Diésel B5 UV S-50 de la adenda 1 (USO INTERNO).
- Tipo de cambio y Brent se recolectan como señales pero **no entran al cálculo v1**.
- Bandeja de salida para poder conectar Kafka o RabbitMQ más adelante.
