# Modelo entidad-relación — GRIFO-12

> Este es el modelo inicial (V1). El modelo vigente de la v2 está en [`modelo-er-v2.md`](modelo-er-v2.md) y el detalle de cada columna en [`diccionario-de-datos.md`](diccionario-de-datos.md).

Modelo de datos compartido por la API (Spring Boot), el panel (Django) y la app (Kotlin, a través de la API).
Base de datos: **PostgreSQL**. El script que crea las tablas es
[`migraciones/V1__modelo_inicial.sql`](migraciones/V1__modelo_inicial.sql); este documento lo explica.

- 28 tablas en 6 módulos, uno por epic de Jira.
- Montos en soles `numeric(12,2)`, volúmenes en galones `numeric(12,3)`, fechas `timestamptz`.
- Los estados y tipos son `varchar` con `CHECK` (no `ENUM` de Postgres), para que JPA y Django los mapeen sin extensiones.
- Las columnas `registrado_por`, `creado_por`, `aprobado_por` y `atendida_por` apuntan a `usuario` (auditoría). No se dibujan en los diagramas para que se lean mejor.

## Vista general

```mermaid
erDiagram
    rol ||--o{ usuario : "define"
    trabajador |o--o| usuario : "accede como"
    trabajador ||--o{ asistencia : "marca"
    turno ||--o{ asistencia : "en"

    producto ||--o{ precio_producto : "tiene historial"
    producto ||--o{ tanque : "se almacena en"
    tanque ||--o{ medicion_tanque : "se mide"
    tanque ||--o{ alerta_tanque : "genera"
    medicion_tanque ||--o{ alerta_tanque : "dispara"

    proveedor ||--o{ oferta_proveedor : "ofrece"
    producto ||--o{ oferta_proveedor : "cotizado en"
    proveedor ||--o{ orden_compra : "recibe"
    oferta_proveedor |o--o{ orden_compra : "basada en"
    producto ||--o{ orden_compra : "pide"
    orden_compra |o--o{ recepcion_cisterna : "se recibe en"
    tanque ||--o{ recepcion_cisterna : "recibe"

    isla ||--o{ surtidor : "tiene"
    surtidor ||--o{ manguera : "tiene"
    tanque ||--o{ manguera : "alimenta"
    isla ||--o{ asignacion_isla : "atendida en"
    turno ||--o{ asignacion_isla : "en"
    trabajador ||--o{ asignacion_isla : "asignado a"
    manguera ||--o{ lectura_contometro : "se lee"
    turno ||--o{ lectura_contometro : "en"
    manguera ||--o{ despacho : "despacha"
    trabajador ||--o{ despacho : "registra"

    cliente ||--o{ pago_cliente : "paga"
    cliente |o--o{ venta : "compra a crédito"

    usuario ||--o{ turno_caja : "abre como cajero"
    turno ||--o{ turno_caja : "en"
    turno_caja ||--o{ movimiento_caja : "registra"
    turno_caja ||--o{ venta : "contiene"
    venta ||--|{ venta_detalle : "tiene"
    producto ||--o{ venta_detalle : "vendido en"
    despacho |o--o| venta_detalle : "se cobra en"
    venta ||--|{ pago_venta : "se paga con"
    venta ||--o| comprobante : "emite"
```

## Autenticación y personal

Epics GRIFO-2 y GRIFO-7 · historias GRIFO-17 y GRIFO-58.

```mermaid
erDiagram
    rol ||--o{ usuario : "define"
    trabajador |o--o| usuario : "accede como"
    trabajador ||--o{ asistencia : "marca"
    turno ||--o{ asistencia : "en"
    trabajador ||--o{ programacion_turno : "tiene"
    turno ||--o{ programacion_turno : "en"
    asistencia ||--o{ sesion_terminal : "suma (V16)"
    usuario ||--o{ ingreso_rechazado : "intentó"

    rol {
        smallint id PK
        varchar codigo UK "ADMIN | CAJERO | PLAYERO"
        varchar nombre
    }
    usuario {
        int id PK
        varchar username UK
        varchar email UK
        varchar password_hash
        varchar pin_hash "solo operadores, V12"
        smallint pin_intentos
        timestamptz pin_bloqueado_hasta
        smallint rol_id FK
        int trabajador_id FK,UK "nulo si no es personal"
        boolean activo
    }
    trabajador {
        int id PK
        char dni UK
        varchar nombres
        varchar apellidos
        date fecha_ingreso
        boolean activo
    }
    turno {
        smallint id PK
        varchar nombre UK "Mañana | Tarde | Noche"
        time hora_inicio
        time hora_fin
    }
    asistencia {
        int id PK
        int trabajador_id FK "una ABIERTA por trabajador (V16)"
        date fecha "la del día en que empieza el turno"
        smallint turno_id FK
        timestamptz hora_entrada
        timestamptz hora_salida
        boolean programada "V16: la jornada"
        timestamptz programado_inicio
        timestamptz programado_fin
        varchar estado "ABIERTA | CERRADA"
        varchar cierre "TRABAJADOR | ADMINISTRADOR | SIN_CIERRE"
        int minutos_trabajados
        int minutos_extra
        int minutos_falta
        int minutos_tardanza
        int cerrada_por FK
        varchar motivo_correccion
    }
    programacion_turno {
        int id PK
        int trabajador_id FK "UK con fecha"
        date fecha
        smallint turno_id FK
        int registrado_por FK
        timestamptz creado_en
    }
    ingreso_rechazado {
        int id PK
        int usuario_id FK
        int terminal_id FK
        timestamptz fecha_hora
        varchar motivo "sesión doble (V16)"
    }
```

## Combustible, inventario y telemetría

Epics GRIFO-3 y GRIFO-75 · historias GRIFO-23, 25–27, 77–79.

```mermaid
erDiagram
    producto ||--o{ precio_producto : "tiene historial"
    producto ||--o{ tanque : "se almacena en"
    tanque ||--o{ medicion_tanque : "se mide"
    tanque ||--o{ alerta_tanque : "genera"
    medicion_tanque ||--o{ alerta_tanque : "dispara"

    producto {
        int id PK
        varchar codigo UK
        varchar nombre
        varchar tipo "COMBUSTIBLE | TIENDA"
        varchar unidad "GAL | L | M3 | UND"
    }
    precio_producto {
        int id PK
        int producto_id FK
        numeric precio
        timestamptz vigente_desde
        timestamptz vigente_hasta "nulo = precio vigente"
        smallint estacion_id FK "V29: nulo = toda la empresa"
        bigint version_precios "V29: versión de ms-precios; nulo si fue manual"
    }
    sincronizacion_precios {
        smallint id PK "siempre 1 (V29)"
        bigint version "última versión de ms-precios aplicada"
        timestamptz actualizado_en
    }
    tanque {
        int id PK
        varchar codigo UK
        int producto_id FK
        numeric capacidad_gal
        numeric nivel_minimo_gal
        numeric nivel_critico_gal
    }
    medicion_tanque {
        bigint id PK
        int tanque_id FK
        timestamptz fecha_hora
        numeric volumen_gal
        varchar origen "MANUAL | TELEMETRIA"
    }
    alerta_tanque {
        int id PK
        int tanque_id FK
        bigint medicion_id FK
        varchar nivel "MINIMO | CRITICO"
        varchar estado "ABIERTA | ATENDIDA"
    }
```

## Proveedores y reabastecimiento

Epic GRIFO-76 · historias GRIFO-25, 83, 85 y 87.

```mermaid
erDiagram
    proveedor ||--o{ oferta_proveedor : "ofrece"
    proveedor ||--o{ orden_compra : "recibe"
    oferta_proveedor |o--o{ orden_compra : "basada en"
    orden_compra |o--o{ recepcion_cisterna : "se recibe en"

    proveedor {
        int id PK
        char ruc UK
        varchar razon_social
        varchar contacto
    }
    oferta_proveedor {
        int id PK
        int proveedor_id FK
        int producto_id FK
        numeric precio_galon
        numeric costo_transporte
        smallint dias_despacho
        date vigente_desde
    }
    orden_compra {
        int id PK
        int proveedor_id FK
        int oferta_id FK
        int producto_id FK
        numeric galones
        numeric costo_total
        varchar estado "BORRADOR | APROBADA | ENVIADA | RECIBIDA | ANULADA"
    }
    recepcion_cisterna {
        int id PK
        int tanque_id FK
        int orden_compra_id FK "nulo si no hubo orden"
        varchar guia_remision
        numeric volumen_gal
        timestamptz fecha_hora
    }
```

## Islas, surtidores y despachos

Epic GRIFO-4 · historias GRIFO-30, 32, 33, 40 y 59.

```mermaid
erDiagram
    isla ||--o{ surtidor : "tiene"
    surtidor ||--o{ manguera : "tiene"
    isla ||--o{ asignacion_isla : "atendida en"
    manguera ||--o{ lectura_contometro : "se lee"
    manguera ||--o{ despacho : "despacha"

    isla {
        smallint id PK
        varchar codigo UK
        varchar nombre
        smallint numero "V14: fijo por estación"
    }
    surtidor {
        int id PK
        smallint isla_id FK
        varchar codigo UK
    }
    manguera {
        int id PK
        int surtidor_id FK
        int tanque_id FK
        smallint numero
    }
    asignacion_isla {
        int id PK
        date fecha
        smallint turno_id FK
        smallint isla_id FK
        int trabajador_id FK
    }
    lectura_contometro {
        int id PK
        int manguera_id FK
        date fecha
        smallint turno_id FK
        numeric lectura_inicial
        numeric lectura_final
    }
    despacho {
        bigint id PK
        uuid uuid_dispositivo UK
        int manguera_id FK
        int trabajador_id FK
        timestamptz fecha_hora
        numeric galones
        numeric monto
    }
```

## Caja, ventas y clientes

Epics GRIFO-5 y GRIFO-6 · historias GRIFO-42, 48, 50, 51, 54, 56 y 57.

```mermaid
erDiagram
    turno_caja ||--o{ movimiento_caja : "registra"
    turno_caja ||--o{ venta : "contiene"
    cliente |o--o{ venta : "compra a crédito"
    cliente ||--o{ pago_cliente : "paga"
    venta ||--|{ venta_detalle : "tiene"
    venta ||--|{ pago_venta : "se paga con"
    venta ||--o| comprobante : "emite"

    turno_caja {
        int id PK
        int cajero_id FK
        smallint turno_id FK
        date fecha
        numeric monto_inicial
        numeric efectivo_esperado
        numeric efectivo_contado
        numeric diferencia
        varchar estado "ABIERTO | CERRADO"
    }
    movimiento_caja {
        int id PK
        int turno_caja_id FK
        varchar tipo "INGRESO | EGRESO"
        numeric monto
        varchar motivo
    }
    venta {
        bigint id PK
        int turno_caja_id FK
        int cliente_id FK "nulo si no es a crédito"
        numeric subtotal
        numeric igv
        numeric total
        varchar estado "EMITIDA | ANULADA"
    }
    venta_detalle {
        bigint id PK
        bigint venta_id FK
        int producto_id FK
        bigint despacho_id FK,UK "solo combustible"
        numeric cantidad
        numeric precio_unitario
        numeric importe
    }
    pago_venta {
        bigint id PK
        bigint venta_id FK
        varchar medio_pago "EFECTIVO | TARJETA | CREDITO"
        numeric monto
    }
    comprobante {
        bigint id PK
        bigint venta_id FK,UK
        varchar tipo "BOLETA | FACTURA | NOTA_VENTA"
        varchar serie
        int numero
    }
    cliente {
        int id PK
        char ruc UK
        varchar razon_social
        numeric limite_credito
        numeric saldo_pendiente
    }
    pago_cliente {
        int id PK
        int cliente_id FK
        numeric monto
        varchar medio_pago
    }
```

## Decisiones de diseño

| Decisión | Por qué |
|---|---|
| Combustible y productos de tienda en una sola tabla `producto`, distinguidos por `tipo` | La venta (GRIFO-43 y 44) usa el mismo detalle para los dos |
| El precio se guarda como historial en `precio_producto` | Una venta antigua debe conservar el precio de su momento. El vigente es el único con `vigente_hasta` nulo (índice único parcial) |
| Precio por estación (V29, ms-precios) | `precio_producto.estacion_id` nulo = precio de toda la empresa; puede haber un vigente por producto y estación y uno de la empresa (índice único sobre `(producto_id, coalesce(estacion_id, 0))`). La venta toma el de la estación de su terminal y, si no hay, el de la empresa. `sincronizacion_precios` guarda hasta qué versión de ms-precios aplicó la API; la cuenta técnica `servicio.precios` (inactiva, sin clave usable) figura en `registrado_por` |
| La manguera apunta al tanque, no al producto | El producto sale del tanque; así el stock por tanque (GRIFO-26) es recepciones − despachos de sus mangueras |
| Lecturas de contómetro por **manguera**, no por surtidor | Cada manguera tiene su propio contómetro. GRIFO-32 dice "por surtidor"; confirmar con el equipo |
| `despacho.uuid_dispositivo` único | La app genera el UUID al guardar sin conexión (GRIFO-40). Si reenvía el mismo despacho, la base lo rechaza en vez de duplicarlo |
| `venta_detalle.despacho_id` único | Un despacho solo se puede cobrar una vez |
| Varios `pago_venta` por venta | Permite pago mixto, por ejemplo parte en efectivo y parte con tarjeta (GRIFO-50) |
| `cliente.saldo_pendiente` guardado, no calculado | Para bloquear la venta a crédito (GRIFO-56) la API bloquea la fila del cliente y valida contra `limite_credito` en la misma transacción. El `CHECK` impide pasarse del límite |
| El arqueo va dentro de `turno_caja` | Hay un solo arqueo por turno (GRIFO-51); una tabla aparte no aporta nada |
| Una medición de tanque sirve para mermas y para telemetría | Merma (GRIFO-27) = stock teórico − última medición; la telemetría simulada (GRIFO-78) inserta mediciones con `origen = TELEMETRIA` |
| Mermas, stock y costo total de abastecimiento no se guardan | Se calculan en la API a partir de los datos base |
| La jornada se guarda en `asistencia` con sus minutos (V16) | Números estables para el pago; se reconstruyen desde las sesiones (`sesion_terminal.asistencia_id`) y la programación. Una sola `ABIERTA` por trabajador (índice único parcial); tras «Cerrar turno» puede abrir otra el mismo día |

## Pendiente de acordar con el equipo

- **Quién aplica las migraciones.** El nombre `V1__…` sigue la convención de Flyway, pensando en que la API lo ejecute al arrancar (GRIFO-13) y que Django use `managed = False` en sus modelos (GRIFO-14). Si se prefiere que Django sea el dueño, hay que cambiarlo antes de escribir código.
- **Vales de consumo** (mencionados en el epic GRIFO-6). Ninguna historia los pide, así que no se modelaron.
- **GRIFO-32 por manguera o por surtidor** (ver la tabla de decisiones).
