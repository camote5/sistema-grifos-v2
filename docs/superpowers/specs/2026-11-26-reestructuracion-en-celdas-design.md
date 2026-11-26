# Reestructuración en celdas por sede

**Fecha:** 26/11/26

## Intención

Que **cada sede sea una instalación completa e independiente** del sistema —su propia API, su propia base
de datos y sus propios fronts—, y que un **centro** reúna lo de todas para el dueño. A esa instalación por
sede la llamamos **celda**.

Por qué (usuario, 26/11/26, al probar la demo con dos sedes en una sola base):

- «cuando un nuevo terminal pide activarse envía a ambos usuarios administrador […]. Deberíamos poder
  identificar en qué sede se encuentra ese terminal y solo enviar la solicitud a dicha sede».
- «Los datos de ventas, combustibles, stock, trabajadores, islas, etc. son independientes por sede».
- «la nueva sede debe tener una cuenta independiente de administrador, solo ver los datos y ventas de su propia
  sede, su propio banco de trabajadores y clientes […]. El único capaz de ver los movimientos de ambas sedes o
  más es la cuenta del dueño en Kotlin (app móvil)» (25/11/26).
- Eligió la opción **C** frente a «una base con los datos marcados por sede» y «una base por sede»: lo que
  más pesa es que **una sede siga vendiendo aunque falle la conexión o el servidor central**.

Es el siguiente paso de la visión de `arquitectura para precios.pdf` (arquitectura celular): `ms-precios`
ya es el centro de precios; ahora las ventas pasan a celdas.

## Metas

1. **Una celda por sede**: gateway, API, base y fronts propios. Una celda no conoce a las otras.
2. **Aislamiento por construcción**: el administrador de una sede solo puede ver su sede porque su celda
   solo tiene los datos de su sede. No depende de filtros en el código.
3. **Autonomía**: con el centro o internet caídos, la celda sigue vendiendo, emitiendo y cerrando cajas con
   lo último que recibió.
4. **Un centro para el dueño**: ve todas las sedes (consolidado y por sede), fija precios y bloquea una sede
   en una emergencia, desde la app Kotlin.
5. **La demo queda como dos celdas y un centro**, en el mismo equipo, con su URL cada una.

## No-metas (en esta reestructuración)

- Partir la API por función (`ms-ventas`, `ms-inventario`, `ms-facturacion`): la celda sigue siendo la API
  actual. Solo se separa por sede.
- Kafka, RabbitMQ u otro gestor de eventos: la sincronización usa la bandeja de salida y HTTP, como
  `ms-precios`. Queda lista para conectar uno después.
- Equipos físicos en cada grifo: se define el modelo; la demo corre todo en un equipo.
- Trabajadores, clientes o stock **compartidos o traspasados entre sedes**.
- Motor de precios con IA.

## Anti-metas

- Que una celda necesite al centro, a `ms-precios` o a otra celda **para vender**.
- Que un administrador de sede vea datos de otra sede, por la vía que sea.
- Que dos sedes emitan comprobantes con la misma serie.
- Que el centro pueda escribir en la base de una celda (o al revés): cada uno es dueño de su base.
- Perder ventas o comprobantes al sincronizar: lo que no llegó se reintenta; nada se sobrescribe.

## Enfoques considerados

| Enfoque | A favor | En contra |
|---|---|---|
| A. Una base, cada fila con su sede | Un despliegue; reportes del dueño simples | El aislamiento depende del código; si cae la base, caen todas |
| B. Una base por sede, una sola API | Aislamiento fuerte; respaldo por sede | Migraciones ×N, reportes cruzando bases, y no da autonomía |
| **C. Una celda por sede y un centro** (elegido) | Autonomía real y aislamiento por construcción; cada sede escala y se opera sola | Hay que sincronizar con el centro y operar N instalaciones |

El usuario eligió **C** el 26/11/26.

## Arquitectura

```mermaid
flowchart TB
    subgraph personas["Quién usa qué"]
        dueno["Dueño<br/>app Kotlin"]
        adm1["Administrador E01<br/>panel web"]
        op1["Operadores E01<br/>terminal web"]
        adm2["Administrador E02<br/>panel web"]
        op2["Operadores E02<br/>terminal web"]
    end

    subgraph centro["CENTRO (una instalación para toda la empresa)"]
        gwc["Gateway nginx"]
        central["ms-central<br/>sedes, dueño, órdenes, consolidación"]
        precios["ms-precios<br/>precios por sede"]
        analitica["analitica (Django)<br/>solo lectura"]
        ia["ia (FastAPI)<br/>asistente del dueño"]
        dbc[("Base central<br/>grifo_central + grifo_precios")]
        gwc --> central & precios & analitica & ia
        central --> dbc
        precios --> dbc
        analitica -. lee .-> dbc
        ia -. pregunta .-> analitica
    end

    subgraph c1["CELDA E01 — Estación principal"]
        gw1["Gateway nginx"]
        api1["API (Spring)<br/>toda la lógica de la sede"]
        db1[("Base de E01")]
        f1["Panel + terminal (React)"]
        gw1 --> api1 & f1
        api1 --> db1
    end

    subgraph c2["CELDA E02 — Sede Norte"]
        gw2["Gateway nginx"]
        api2["API (Spring)"]
        db2[("Base de E02")]
        f2["Panel + terminal (React)"]
        gw2 --> api2 & f2
        api2 --> db2
    end

    dueno --> gwc
    adm1 & op1 --> gw1
    adm2 & op2 --> gw2

    api1 -- "1. pide precios de su sede" --> precios
    api2 -- "1. pide precios de su sede" --> precios
    api1 -- "2. envía lo ocurrido · 3. pide órdenes" --> central
    api2 -- "2. envía lo ocurrido · 3. pide órdenes" --> central
    externos["Petroperú · SUNAT (tipo de cambio) · Brent"] --> precios
    api1 & api2 -- "comprobantes" --> sunat["SUNAT / PSE"]
```

**Toda la comunicación la inicia la celda** (flechas 1, 2 y 3): pide precios, envía lo ocurrido y pregunta
si hay órdenes. Así funciona detrás del router de un grifo sin abrir puertos, y si no hay conexión la celda
simplemente lo intenta más tarde.

### Qué vive dónde

| Dato o función | Celda | Centro |
|---|---|---|
| Islas, surtidores, mangueras, terminales y equipos | ✔ dueña | copia de solo lectura |
| Tanques, ramales, stock, recepciones, mediciones | ✔ dueña | copia |
| Trabajadores, cuentas de operador y del administrador | ✔ dueña | — |
| Turnos, programación, asistencia | ✔ dueña | — |
| Clientes, vehículos, líneas de crédito, pagos | ✔ dueña | copia de saldos |
| Ventas, cajas, comprobantes, notas de crédito | ✔ dueña | copia |
| Solicitudes de activación e ingreso de terminales | ✔ dueña | — |
| Precio vigente de la sede | copia local | ✔ `ms-precios` es el dueño |
| Catálogo de combustibles (8 claves) | misma migración en cada celda | misma migración |
| Registro de sedes, serie de comprobantes de cada una | su propia fila | ✔ `ms-central` es el dueño |
| Cuenta del dueño | — | ✔ |
| Reportes consolidados, asistente del dueño | — | ✔ |
| Órdenes del dueño (bloqueo de emergencia) | las ejecuta | ✔ las emite |

### La celda

Es **la API, la base y los fronts de hoy**, desplegados una vez por sede y en **modo celda**:

- Configuración nueva: `GRIFO_SEDE_CODIGO` (p. ej. `E02`), `GRIFO_CENTRAL_URL`, `GRIFO_CELDA_CLAVE` (su clave
  ante el centro) y `GRIFO_PRECIOS_URL` (ya existe).
- Su base tiene **una sola estación**: la suya. En modo celda no se pueden crear más (`POST /estaciones` → 409).
  El modelo no cambia: `estacion_id` sigue existiendo y siempre vale lo mismo.
- **La serie de comprobantes la asigna el centro** al registrar la sede (F00n, B00n, FC0n, BC0n), no «la primera
  libre de mi base»: dos celdas no pueden coincidir.
- **Sus cuentas son suyas**: el administrador y los operadores de E02 solo existen en la base de E02. Firma sus
  propios tokens con su propia llave.
- Además acepta tokens del **centro** con rol `DUENO` (verificados con el JWKS del centro, guardado en caché):
  solo lectura y el bloqueo de emergencia. Así la app del dueño puede ver una sede en vivo.
- **Bandeja de salida**: cada hecho que le interesa al centro (venta, anulación, caja cerrada, comprobante y su
  estado en SUNAT, recepción, medición, alerta de tanque, saldo de crédito, alta o baja de terminal) se guarda
  en `evento_salida` **en la misma transacción** que el hecho. Un envío en segundo plano los manda en orden y
  por lotes al centro; reintenta con espera creciente. Vender nunca espera a ese envío.
- **Latido y órdenes**: cada 30 s envía su estado (versión, hora, última venta, pendientes por enviar) y recibe
  las órdenes pendientes (bloquear o desbloquear la sede). Las ejecuta y confirma.
- Precios: pide a `ms-precios` solo los de **su sede**, con su propia clave. Sigue vendiendo con su copia.

Con esto, lo que el usuario reportó se resuelve sin código de filtrado: una terminal nueva abre el enlace de
**su** sede, la solicitud queda en la base de esa celda y solo la ve su administrador.

### El centro

- **`ms-central`** (nuevo, Spring Boot, carpeta `central/`, base `grifo_central`):
  - **Sedes**: código, nombre, dirección, anexo SUNAT, número de serie asignado, URL pública de la celda, hash de
    su clave, estado (último latido, versión, atraso de sincronización).
  - **Dueño**: su cuenta y su ingreso. Es el emisor de sus tokens (RS256, JWKS público).
  - **Recepción**: `POST /api/v1/celdas/eventos` (lote con número correlativo por celda; idempotente: lo ya
    recibido se ignora) → **modelo consolidado** de solo lectura, con la sede en cada fila.
  - **Órdenes**: el dueño bloquea o desbloquea una sede; la celda la recoge en su siguiente latido.
  - **Alertas**: sede sin latido, sincronización atrasada, comprobantes sin enviar.
- **`ms-precios`** (existe): entrega precios por sede a cada celda con **una clave por celda**; valida los tokens
  del dueño con el JWKS del centro (hoy usa el de la API).
- **`analitica`** (existe, Django, solo lectura): pasa a leer el **modelo consolidado** del centro; solo para el
  dueño. Los reportes del administrador de una sede los sigue dando su propia celda.
- **`ia`** (existe): pasa al centro, para el dueño.

### La app del dueño (Kotlin)

Hoy habla con una sola API. Pasa a:

| Pantalla | De dónde sale |
|---|---|
| Ingreso | `ms-central` |
| Inicio, ventas, reportes (todas las sedes o una) | `analitica` del centro |
| Precios y precio de emergencia | `ms-precios` |
| Emergencia: bloquear una sede | `ms-central` (orden) |
| Monitor en vivo de una sede | la celda, directo, con el token del dueño; si no responde, el último estado conocido del centro |
| Asistente | `ia` del centro |

El panel web queda **solo para el administrador de cada sede**; el dueño usa la app. (Decisión mía: ver al final.)

### Qué pasa cuando algo falla

| Falla | La sede | El dueño |
|---|---|---|
| Internet de la sede o el centro caídos | Vende, emite y cierra cajas normal. Guarda lo pendiente | Ve la sede «sin conexión desde las HH:MM» y sus datos hasta ese momento |
| `ms-precios` caído | Vende con el último precio | No puede cambiar precios hasta que vuelva |
| SUNAT o el PSE caídos | Los comprobantes quedan en cola (ya existe) | Alerta de comprobantes sin enviar |
| Cae la celda de E01 | E01 no vende | E02 no se entera; el centro avisa |
| Vuelve la conexión | Envía lo pendiente en orden; recibe precios y órdenes | El consolidado se pone al día solo |

### Seguridad

- Cada celda tiene **su propia clave** ante el centro y ante `ms-precios`; se puede revocar sin tocar a las demás.
- Todo el tráfico celda ↔ centro va cifrado (HTTPS o red privada).
- El centro nunca tiene las contraseñas ni los PIN de una sede; la celda nunca tiene la cuenta del dueño.
- El certificado de SUNAT está en cada celda (emite sola). Si una celda se pierde o la roban: se revoca su clave
  y el certificado. En equipos dentro del grifo, disco cifrado.
- Las rutas entre servicios no se publican hacia las personas (como hoy `/api/v1/interno/`).

## Plan de reestructuración

Cada fase entrega algo que funciona y se prueba solo; cada una tendrá su propio diseño corto y su plan.

| Fase | Qué se hace | Qué entrega | Depende de |
|---|---|---|---|
| **1. Modo celda** | La API aprende `GRIFO_SEDE_CODIGO`: una sola estación, serie asignada por configuración, precios solo de su sede con su clave. `ms-precios` acepta una clave por celda. La demo se despliega como **dos celdas** (dos bases, dos URL) | **Lo que el usuario pidió**: cada sede con su administrador, sus datos y sus solicitudes de activación | — |
| **2. Datos de la demo** | E01 se queda con la base actual sin la estación E02; E02 nace en una base nueva con su banco de datos | Dos sedes reales para probar | 1 |
| **3. ms-central: sedes y dueño** | Registro de sedes y series, cuenta e ingreso del dueño (JWKS), latido de las celdas, órdenes de bloqueo; la celda acepta tokens del dueño | El dueño entra una vez y puede ver o bloquear cualquier sede | 1 |
| **4. Sincronización** | Bandeja de salida en la celda, recepción idempotente y modelo consolidado en el centro | El centro tiene las ventas, cajas, comprobantes y stock de todas las sedes | 3 |
| **5. Analítica e IA en el centro** | `analitica` lee el consolidado; reportes por sede y totales; `ia` en el centro | Estadísticas del dueño | 4 |
| **6. App del dueño** | La app Kotlin usa el centro (y la celda para el monitor en vivo) | El dueño ve todo desde el móvil | 3, 5 |
| **7. Operación** | Despliegue y respaldo por celda, monitoreo, pruebas de caída (sede sin internet, centro caído), alta de una sede nueva con un comando | Manual para sumar la sede N | 4 |
| **8. Alta disponibilidad** | El plan HA se reorienta: **el centro** va en alta disponibilidad (es lo único compartido); cada celda es autónoma con respaldo y réplica local | Sin punto único de falla para el dueño | 7 |
| Más adelante | Gestor de eventos en lugar del envío por HTTP; equipos dentro de cada grifo; partir la celda por función | — | — |

**El pedido del 26/11 queda resuelto al terminar las fases 1 y 2.** Las fases 3 a 6 le devuelven al dueño la
vista de todas las sedes, que entre tanto se consulta sede por sede.

### Qué se conserva de lo ya hecho

- `ms-precios`, el catálogo de combustibles, el precio por estación (V29), la activación de equipos, el panel y
  la terminal: **no se rehacen**. La celda es la API actual.
- El trabajo «multisede con cada fila marcada» **ya no hace falta**: no se agrega `estacion_id` a trabajadores,
  clientes ni turnos.
- `banco_completo.py` cambia de enfoque: en vez de crear la sede E02 dentro de la misma API, carga el banco de
  **una celda**.

### Compatibilidad entre versiones

Las celdas se actualizan una por una, así que el centro y `ms-precios` deben entender a una celda de la versión
anterior: los contratos (lote de eventos, latido, precios) llevan número de versión y solo crecen (se agrega; lo
que se quita, una versión después).

## Demo (este equipo)

| Instalación | Servicios | Base | Enlace |
|---|---|---|---|
| Centro | `ms-central`, `ms-precios`, `analitica`, `ia`, gateway | `grifo_central`, `grifo_precios` | Funnel :10000 |
| Celda E01 | API, gateway con panel y terminal | `grifo_e01` (la actual) | Funnel :443 (el de hoy) |
| Celda E02 | API, gateway con panel y terminal | `grifo_e02` (nueva) | Funnel :8443 |

Tres proyectos de Docker Compose, redes separadas: una celda no alcanza la base de la otra ni la del centro.

## Restricciones

- Reglas del repositorio: migraciones nuevas, nunca editar las existentes; sin credenciales en el código; dinero
  con decimales exactos; identificadores en español sin tildes; ramas y PR hacia `develop`.
- Cambia una regla de `AGENTS.md`: «una sola API que escribe» pasa a «**cada servicio escribe solo en su base**:
  la celda en la suya, `ms-central` en `grifo_central`, `ms-precios` en `grifo_precios`; `analitica` solo lee».
- Stack igual al actual: Spring Boot 4.2, Java 25, PostgreSQL 17, Flyway, React, Kotlin.
- La demo no puede quedar sin vender durante la migración: cada fase se despliega con respaldo previo y vuelta atrás.

## Qué queda al criterio de quien construya

- Nombres internos, forma exacta de los lotes de eventos y de las tablas del consolidado (cada fase lo detalla).
- Cada cuánto envía la celda (propuesta: al momento y, si falla, con espera creciente hasta 5 min).

## Decisiones mías (para revisar)

- **El dueño no usa el panel web**: solo la app. El panel es de cada administrador de sede.
- **La celda inicia toda la comunicación** (pide precios, envía eventos, recoge órdenes).
- **Sincronización por bandeja de salida y HTTP**, no replicación de PostgreSQL ni gestor de eventos.
- **Cada celda emite sus comprobantes a SUNAT** con el certificado en la celda.
- **`ms-central` es un servicio nuevo**, separado de `ms-precios`.
- **Analítica e IA son del centro y solo para el dueño**; el administrador usa los reportes de su celda.
- En la demo, **E02 nace en una base nueva** y se retira de la base de E01 (son datos de prueba).
- Demo en tres puertos de Funnel (443, 8443, 10000).

## Decisiones que son del usuario

1. **Dónde corre cada celda en producción**: un equipo dentro de cada grifo (autonomía total aunque se corte
   internet) o un servidor por sede en la nube (aislada de las demás, pero depende del internet del grifo).
2. **Datos de E02 en la demo**: empezar de cero (propuesto) o trasladar las 30 ventas de prueba que ya tiene.
3. **¿El dueño necesita también un panel web?**
4. **Orden**: ¿fases 1 y 2 primero (lo que pidió el 26/11) y el centro después?
