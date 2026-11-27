# Modelo entidad-relación — GRIFO v2

Generado desde el esquema real de las tres bases (migraciones aplicadas en orden). El detalle de cada columna está en el [diccionario de datos](diccionario-de-datos.md). El modelo inicial de la v1 sigue en [`modelo-er.md`](modelo-er.md) como historia.

## Cómo se reparten los datos

La v2 está organizada en **celdas**: cada sede corre su propia API con su propia base, y un **centro** reúne lo de todas para el dueño. Los precios los calcula un servicio aparte.

```mermaid
flowchart LR
    subgraph S1["Sede E01"]
        API1["API Spring Boot"] --> BD1[("Base de la sede")]
    end
    subgraph S2["Sede E02"]
        API2["API Spring Boot"] --> BD2[("Base de la sede")]
    end
    API1 -- "bandeja de salida" --> C["ms-central"]
    API2 -- "bandeja de salida" --> C
    C --> BDC[("Base del centro: sedes, dueño, órdenes y consolidado")]
    P["ms-precios"] --> BDP[("Base de precios")]
    P -- "precios publicados" --> API1
    P -- "precios publicados" --> API2
```

- Ninguna base tiene llaves foráneas hacia otra: se comunican por la API con bandejas de salida (se anota el cambio en la misma transacción y se envía después, con reintentos).
- En los diagramas no se dibujan las referencias de auditoría a `usuario` (`creado_por`, `registrado_por`, `anulada_por`…), para que se lean mejor; sí están en el diccionario.
- Notación: `||--o{` uno a muchos obligatorio; `|o--o{` uno a muchos opcional. La etiqueta es la columna FK.

# Base de cada sede

56 tablas en 8 módulos.

## Vista general

Cada caja es un módulo con su número de tablas; cada flecha, cuántas llaves foráneas van de un módulo a otro (sin las de auditoría a `usuario`). El detalle de cada módulo viene después.

```mermaid
flowchart LR
    M0["Empresa, sedes y acceso<br/>10 tablas"]
    M1["Personal y jornadas<br/>6 tablas"]
    M2["Playa, tanques y precios<br/>9 tablas"]
    M3["Inventario<br/>6 tablas"]
    M4["Caja y ventas<br/>6 tablas"]
    M5["Facturación electrónica<br/>4 tablas"]
    M6["Clientes y crédito<br/>9 tablas"]
    M7["Auditoría, IA e integración<br/>6 tablas"]
    M0 -- "4" --> M2
    M0 -- "3" --> M4
    M0 -- "1" --> M5
    M0 -- "1" --> M7
    M1 -- "2" --> M0
    M1 -- "1" --> M2
    M1 -- "2" --> M4
    M2 -- "1" --> M0
    M2 -- "1" --> M1
    M2 -- "5" --> M3
    M2 -- "3" --> M4
    M2 -- "1" --> M6
    M4 -- "1" --> M5
    M4 -- "2" --> M6
    M6 -- "2" --> M4
```

## Empresa, sedes y acceso

Quién es la empresa, sus estaciones, las cuentas y cómo se ingresa desde cada terminal.

Las tablas de otros módulos aparecen sin columnas.

```mermaid
erDiagram
    asistencia |o--o{ sesion_terminal : "asistencia_id"
    estacion ||--o{ terminal : "estacion_id"
    isla |o--o{ terminal : "isla_id"
    rol ||--o{ usuario : "rol_id"
    sesion_terminal |o--o{ sesion_renovacion : "sesion_terminal_id"
    terminal |o--o{ ingreso_rechazado : "terminal_id"
    terminal |o--o{ solicitud_activacion : "terminal_id"
    terminal ||--o{ sesion_terminal : "terminal_id"
    trabajador |o--o{ usuario : "trabajador_id"
    empresa {
        smallint id PK
        char ruc
        varchar razon_social
        varchar nombre_comercial
        varchar direccion_fiscal
        char ubigeo
    }
    estacion {
        smallint id PK
        varchar codigo
        varchar nombre
        varchar direccion
        char codigo_sunat
        bool activo
        bool bloqueada
        varchar bloqueo_motivo
        timestamptz bloqueada_en
        integer bloqueada_por FK
    }
    rol {
        smallint id PK
        varchar codigo
        varchar nombre
    }
    usuario {
        integer id PK
        varchar username
        varchar email
        varchar password_hash
        smallint rol_id FK
        integer trabajador_id FK
        bool activo
        timestamptz creado_en
        varchar pin_hash
        smallint pin_intentos
        timestamptz pin_bloqueado_hasta
    }
    intento_login {
        varchar username PK
        smallint intentos
        timestamptz bloqueado_hasta
        timestamptz actualizado_en
    }
    terminal {
        integer id PK
        smallint estacion_id FK
        smallint isla_id FK
        varchar codigo
        varchar nombre
        char credencial_hash
        char activacion_hash
        timestamptz activacion_vence
        timestamptz activada_en
        bool activo
        smallint numero
    }
    solicitud_activacion {
        bigint id PK
        varchar referencia
        integer terminal_id FK
        char secreto_hash
        char codigo_hash
        varchar estado
        smallint intentos
        timestamptz creada_en
        timestamptz vence_en
        integer resuelta_por FK
        timestamptz resuelta_en
        varchar motivo_rechazo
        timestamptz usada_en
        timestamptz desvinculada_en
        integer desvinculada_por FK
    }
    sesion_terminal {
        bigint id PK
        integer usuario_id FK
        integer terminal_id FK
        timestamptz inicio
        timestamptz fin
        varchar motivo_fin
        varchar estado
        integer resuelta_por FK
        timestamptz resuelta_en
        varchar motivo_rechazo
        integer asistencia_id FK
        timestamptz vence_en
    }
    sesion_renovacion {
        bigint id PK
        integer usuario_id FK
        bigint sesion_terminal_id FK
        uuid familia
        char token_hash
        timestamptz creado_en
        timestamptz vence_en
        timestamptz usado_en
        timestamptz revocado_en
    }
    ingreso_rechazado {
        integer id PK
        integer usuario_id FK
        integer terminal_id FK
        timestamptz fecha_hora
        varchar motivo
    }
```

| Tabla | Qué guarda |
|---|---|
| `empresa` | La empresa emisora ante SUNAT: un solo RUC para todas las estaciones (siempre una fila). |
| `estacion` | Cada estación (sede) de la empresa. Es un establecimiento ante SUNAT y se puede bloquear a distancia. |
| `rol` | Roles del sistema: ADMIN, OPERADOR, DUENO y REPORTES (cuenta de servicio de la IA). |
| `usuario` | Cuentas de acceso. El operador ingresa con contraseña o con PIN; el PIN y la contraseña se guardan solo como hash. |
| `intento_login` | Intentos fallidos de ingreso con contraseña por nombre de usuario: cinco seguidos bloquean 15 minutos. |
| `terminal` | Terminales de playa de cada estación. La isla n tiene las terminales 2n-1 y 2n. |
| `solicitud_activacion` | Pedido de un equipo para activarse como terminal: el administrador lo aprueba y entrega un código de un solo uso. |
| `sesion_terminal` | Cada ingreso a una terminal: quién trabajó, dónde, desde cuándo, si el administrador lo aprobó y cómo terminó. |
| `sesion_renovacion` | Renovaciones de la sesión del navegador: el acceso dura 15 minutos y se renueva con una cookie que rota en cada uso. |
| `ingreso_rechazado` | Ingresos rechazados porque la cuenta ya tenía una sesión vigente; se muestran como anomalías. |

## Personal y jornadas

Trabajadores, contratos, turnos programados y la jornada que deja cada turno trabajado.

Las tablas de otros módulos aparecen sin columnas.

```mermaid
erDiagram
    isla ||--o{ asignacion_isla : "isla_id"
    trabajador ||--o{ asignacion_isla : "trabajador_id"
    trabajador ||--o{ asistencia : "trabajador_id"
    trabajador ||--o{ contrato_trabajador : "trabajador_id"
    trabajador ||--o{ programacion_turno : "trabajador_id"
    turno ||--o{ asignacion_isla : "turno_id"
    turno ||--o{ asistencia : "turno_id"
    turno ||--o{ programacion_turno : "turno_id"
    trabajador {
        integer id PK
        char dni
        varchar nombres
        varchar apellidos
        varchar telefono
        date fecha_ingreso
        bool activo
    }
    contrato_trabajador {
        integer id PK
        integer trabajador_id FK
        varchar tipo
        varchar cargo
        date fecha_inicio
        date fecha_fin
        date termino
        varchar motivo_termino
        varchar observacion
        timestamptz anulado_en
        integer anulado_por FK
        varchar motivo_anulacion
        integer registrado_por FK
        timestamptz creado_en
    }
    turno {
        smallint id PK
        varchar nombre
        time hora_inicio
        time hora_fin
    }
    programacion_turno {
        integer id PK
        integer trabajador_id FK
        date fecha
        smallint turno_id FK
        integer registrado_por FK
        timestamptz creado_en
    }
    asistencia {
        integer id PK
        integer trabajador_id FK
        date fecha
        smallint turno_id FK
        timestamptz hora_entrada
        timestamptz hora_salida
        bool programada
        timestamptz programado_inicio
        timestamptz programado_fin
        varchar estado
        varchar cierre
        integer minutos_trabajados
        integer minutos_extra
        integer minutos_falta
        integer minutos_tardanza
        integer cerrada_por FK
        varchar motivo_correccion
    }
    asignacion_isla {
        integer id PK
        date fecha
        smallint turno_id FK
        smallint isla_id FK
        integer trabajador_id FK
    }
```

| Tabla | Qué guarda |
|---|---|
| `trabajador` | Personal de la empresa. Un trabajador puede tener una cuenta de usuario. |
| `contrato_trabajador` | Contratos sucesivos de cada trabajador (D. Leg. 728), con término y anulación auditados. |
| `turno` | Plantilla de turnos del grifo: mañana, tarde y noche con su horario. |
| `programacion_turno` | Turno que le toca a cada trabajador cada día. Sin fila ese día, el trabajador descansa. |
| `asistencia` | La jornada que deja cada turno trabajado: horas reales frente a las programadas y minutos trabajados, extra, en falta y de tardanza. |
| `asignacion_isla` | Reservada del modelo inicial (V1); la v2 no la usa. En la v2 la isla la da la terminal donde ingresa el operador. |

## Playa, tanques y precios

Cómo está construida la playa (isla, surtidor, manguera, ramal, tanque) y qué se vende a qué precio.

Las tablas de otros módulos aparecen sin columnas.

```mermaid
erDiagram
    combustible |o--o{ producto : "combustible_clave"
    estacion |o--o{ precio_producto : "estacion_id"
    estacion ||--o{ isla : "estacion_id"
    estacion ||--o{ ramal : "estacion_id"
    estacion ||--o{ tanque : "estacion_id"
    isla ||--o{ surtidor : "isla_id"
    manguera ||--o{ lectura_contometro : "manguera_id"
    producto ||--o{ precio_producto : "producto_id"
    producto ||--o{ tanque : "producto_id"
    ramal ||--o{ manguera : "ramal_id"
    surtidor ||--o{ manguera : "surtidor_id"
    tanque ||--o{ manguera : "tanque_id"
    tanque ||--o{ ramal : "tanque_id"
    turno ||--o{ lectura_contometro : "turno_id"
    isla {
        smallint id PK
        varchar codigo
        varchar nombre
        bool activo
        smallint estacion_id FK
        timestamptz creado_en
        smallint numero
    }
    surtidor {
        integer id PK
        smallint isla_id FK
        varchar codigo
        bool activo
        timestamptz creado_en
        smallint numero
    }
    manguera {
        integer id PK
        integer surtidor_id FK
        integer tanque_id FK
        smallint numero
        bool activo
        timestamptz creado_en
        integer ramal_id FK
    }
    ramal {
        integer id PK
        smallint estacion_id FK
        integer tanque_id FK
        smallint numero
        varchar codigo
        bool activo
        timestamptz creado_en
    }
    tanque {
        integer id PK
        varchar codigo
        integer producto_id FK
        numeric capacidad_gal
        numeric nivel_minimo_gal
        numeric nivel_critico_gal
        bool activo
        smallint estacion_id FK
        timestamptz creado_en
    }
    combustible {
        varchar clave PK
        varchar codigo
        varchar nombre
        varchar nombre_corto
        varchar unidad
        char letra_ramal
        smallint orden
    }
    producto {
        integer id PK
        varchar codigo
        varchar nombre
        varchar tipo
        varchar unidad
        bool activo
        timestamptz creado_en
        char letra_ramal
        varchar combustible_clave FK
    }
    precio_producto {
        integer id PK
        integer producto_id FK
        numeric precio
        timestamptz vigente_desde
        timestamptz vigente_hasta
        integer registrado_por FK
        smallint estacion_id FK
        bigint version_precios
    }
    lectura_contometro {
        integer id PK
        integer manguera_id FK
        date fecha
        smallint turno_id FK
        numeric lectura_inicial
        numeric lectura_final
        integer registrado_por FK
    }
```

| Tabla | Qué guarda |
|---|---|
| `isla` | Islas de cada estación, numeradas del 1 al 20. |
| `surtidor` | Surtidores de cada isla (S1, S2…), hasta 9 por isla. |
| `manguera` | Mangueras de cada surtidor. Cada una sale de un ramal de un tanque y despacha el combustible de ese tanque. |
| `ramal` | Salidas de cada tanque, numeradas por combustible en la estación (P-R-1, P-R-2…). Un ramal retirado no se reutiliza. |
| `tanque` | Tanques de combustible de cada estación, con su capacidad y sus niveles mínimo y crítico. |
| `combustible` | Catálogo estándar de combustibles (GASOHOL_REGULAR, DIESEL_B5…), común a todas las sedes y a ms-precios. |
| `producto` | Combustibles que vende la estación, enlazados al catálogo estándar. |
| `precio_producto` | Historial de precios por producto y estación. El vigente es el que tiene vigente_hasta vacío. |
| `lectura_contometro` | Lecturas inicial y final del contómetro de cada manguera por turno. |

## Inventario

Lo que entra y lo que se mide en cada tanque. El stock y la merma se calculan, no se guardan.

Las tablas de otros módulos aparecen sin columnas.

```mermaid
erDiagram
    medicion_tanque ||--o{ alerta_tanque : "medicion_id"
    oferta_proveedor |o--o{ orden_compra : "oferta_id"
    orden_compra |o--o{ recepcion_cisterna : "orden_compra_id"
    producto ||--o{ oferta_proveedor : "producto_id"
    producto ||--o{ orden_compra : "producto_id"
    proveedor ||--o{ oferta_proveedor : "proveedor_id"
    proveedor ||--o{ orden_compra : "proveedor_id"
    tanque ||--o{ alerta_tanque : "tanque_id"
    tanque ||--o{ medicion_tanque : "tanque_id"
    tanque ||--o{ recepcion_cisterna : "tanque_id"
    recepcion_cisterna {
        integer id PK
        integer tanque_id FK
        integer orden_compra_id FK
        varchar guia_remision
        numeric volumen_gal
        timestamptz fecha_hora
        integer registrado_por FK
    }
    medicion_tanque {
        bigint id PK
        integer tanque_id FK
        timestamptz fecha_hora
        numeric volumen_gal
        varchar origen
        integer registrado_por FK
    }
    alerta_tanque {
        integer id PK
        integer tanque_id FK
        bigint medicion_id FK
        varchar nivel
        varchar estado
        timestamptz creada_en
        timestamptz atendida_en
        integer atendida_por FK
    }
    proveedor {
        integer id PK
        char ruc
        varchar razon_social
        varchar contacto
        varchar telefono
        varchar email
        bool activo
    }
    oferta_proveedor {
        integer id PK
        integer proveedor_id FK
        integer producto_id FK
        numeric precio_galon
        numeric costo_transporte
        smallint dias_despacho
        date vigente_desde
        date vigente_hasta
    }
    orden_compra {
        integer id PK
        integer proveedor_id FK
        integer oferta_id FK
        integer producto_id FK
        numeric galones
        numeric precio_galon
        numeric costo_transporte
        numeric costo_total
        varchar estado
        integer creado_por FK
        timestamptz creado_en
        integer aprobado_por FK
        timestamptz aprobado_en
    }
```

| Tabla | Qué guarda |
|---|---|
| `recepcion_cisterna` | Ingreso de combustible a un tanque desde una cisterna, con su guía de remisión. |
| `medicion_tanque` | Medición física del volumen de un tanque. Sirve para calcular la merma. |
| `alerta_tanque` | Reservada del modelo inicial (V1); la v2 no la usa. El nivel de cada tanque (NORMAL, BAJO o CRITICO) se calcula al consultar el stock. |
| `proveedor` | Reservada del modelo inicial (V1); la v2 no la usa. Proveedores de combustible. |
| `oferta_proveedor` | Reservada del modelo inicial (V1); la v2 no la usa. Condiciones que ofrece cada proveedor. |
| `orden_compra` | Reservada del modelo inicial (V1); la v2 no la usa. Órdenes de compra a proveedores. |

## Caja y ventas

La caja de cada operador y la venta, que se guarda en una sola transacción con sus despachos, pagos y comprobante.

Las tablas de otros módulos aparecen sin columnas.

```mermaid
erDiagram
    cliente |o--o{ venta : "cliente_id"
    despacho |o--o{ venta_detalle : "despacho_id"
    estacion ||--o{ turno_caja : "estacion_id"
    manguera ||--o{ despacho : "manguera_id"
    producto ||--o{ venta_detalle : "producto_id"
    tanque ||--o{ despacho : "tanque_id"
    terminal ||--o{ venta : "terminal_id"
    trabajador ||--o{ despacho : "trabajador_id"
    turno ||--o{ turno_caja : "turno_id"
    turno_caja ||--o{ movimiento_caja : "turno_caja_id"
    turno_caja ||--o{ venta : "turno_caja_id"
    unidad_cliente |o--o{ venta : "unidad_id"
    usuario ||--o{ turno_caja : "operador_id"
    venta ||--o{ pago_venta : "venta_id"
    venta ||--o{ venta_detalle : "venta_id"
    turno_caja {
        integer id PK
        integer operador_id FK
        smallint turno_id FK
        date fecha
        timestamptz abierto_en
        timestamptz cerrado_en
        numeric monto_inicial
        numeric efectivo_esperado
        numeric efectivo_contado
        numeric diferencia
        varchar estado
        smallint estacion_id FK
        integer cerrado_por FK
        varchar observacion
        numeric efectivo_declarado
        timestamptz entregado_en
    }
    movimiento_caja {
        integer id PK
        integer turno_caja_id FK
        varchar tipo
        numeric monto
        varchar motivo
        timestamptz fecha_hora
        integer registrado_por FK
    }
    despacho {
        bigint id PK
        uuid uuid_dispositivo
        integer manguera_id FK
        integer trabajador_id FK
        timestamptz fecha_hora
        numeric galones
        numeric precio_unitario
        numeric monto
        timestamptz sincronizado_en
        integer tanque_id FK
    }
    venta {
        bigint id PK
        integer turno_caja_id FK
        integer cliente_id FK
        timestamptz fecha_hora
        numeric subtotal
        numeric igv
        numeric total
        varchar estado
        uuid uuid
        integer terminal_id FK
        timestamptz anulada_en
        integer anulada_por FK
        varchar motivo_anulacion
        integer unidad_id FK
        integer kilometraje
    }
    venta_detalle {
        bigint id PK
        bigint venta_id FK
        integer producto_id FK
        bigint despacho_id FK
        numeric cantidad
        numeric precio_unitario
        numeric importe
    }
    pago_venta {
        bigint id PK
        bigint venta_id FK
        varchar medio_pago
        numeric monto
        varchar referencia
    }
```

| Tabla | Qué guarda |
|---|---|
| `turno_caja` | Caja de un operador en un turno: se abre, el operador la entrega con el efectivo declarado y el administrador la cierra. |
| `movimiento_caja` | Ingresos y egresos de efectivo fuera de las ventas, dentro de una caja. |
| `despacho` | Combustible que salió por una manguera. Se crea al vender y guarda el tanque del que salió. |
| `venta` | Venta registrada en una terminal. El uuid evita registrarla dos veces si la terminal reintenta. |
| `venta_detalle` | Líneas de la venta. Cada línea apunta a su despacho, y un despacho se vende una sola vez. |
| `pago_venta` | Medios con que se pagó una venta. Deben sumar exactamente el total. |

## Facturación electrónica

Comprobantes ante SUNAT: series, numeración sin huecos, envío en cola y verificación del cliente.

Las tablas de otros módulos aparecen sin columnas.

```mermaid
erDiagram
    comprobante |o--o{ comprobante : "comprobante_ref_id"
    comprobante ||--o{ comprobante_archivo : "comprobante_id"
    estacion ||--o{ serie_comprobante : "estacion_id"
    serie_comprobante ||--o{ comprobante : "serie_id"
    venta ||--o{ comprobante : "venta_id"
    serie_comprobante {
        smallint id PK
        smallint estacion_id FK
        char tipo
        char serie
        integer ultimo_numero
        bool activa
    }
    comprobante {
        bigint id PK
        bigint venta_id FK
        smallint serie_id FK
        char tipo
        char serie
        integer numero
        timestamptz fecha_emision
        char cliente_tipo_doc
        varchar cliente_num_doc
        varchar cliente_nombre
        varchar cliente_direccion
        numeric gravada
        numeric igv
        numeric total
        bigint comprobante_ref_id FK
        char motivo_codigo
        varchar motivo_descripcion
        varchar estado
        smallint intentos
        timestamptz proximo_intento
        timestamptz enviado_en
        timestamptz respondido_en
        varchar codigo_respuesta
        text mensaje_respuesta
        varchar hash
        text qr
        text enlace_pdf
        text enlace_xml
        text enlace_cdr
        integer creado_por FK
        varchar cliente_verificacion
        timestamptz en_duda_desde
    }
    comprobante_archivo {
        bigint comprobante_id PK,FK
        varchar nombre
        bytea xml
        timestamptz firmado_en
        bytea cdr
        timestamptz cdr_en
    }
    documento_verificado {
        char tipo_doc PK
        varchar numero PK
        varchar nombre
        varchar direccion
        varchar estado
        varchar condicion
        timestamptz verificado_en
        varchar fuente
    }
```

| Tabla | Qué guarda |
|---|---|
| `serie_comprobante` | Series de comprobantes de cada estación (F001, B001…) y el último número usado. |
| `comprobante` | Boletas, facturas y notas de crédito. Nunca se borran ni se editan: solo avanza su estado de envío a SUNAT. |
| `comprobante_archivo` | XML firmado de cada comprobante, tal como se envía a SUNAT, y el CDR que SUNAT devuelve. |
| `documento_verificado` | Caché de DNI y RUC verificados con RENIEC y SUNAT: el DNI vale 365 días y el RUC 30. |

## Clientes y crédito

Empresas con línea de crédito mensual, sus unidades autorizadas, consumos, pagos y devoluciones.

Las tablas de otros módulos aparecen sin columnas.

```mermaid
erDiagram
    cliente ||--o{ devolucion_credito : "cliente_id"
    cliente ||--o{ historial_linea_credito : "cliente_id"
    cliente ||--o{ movimiento_credito : "cliente_id"
    cliente ||--o{ pago_cliente : "cliente_id"
    cliente ||--o{ unidad_cliente : "cliente_id"
    devolucion_credito |o--o{ documento_adjunto : "devolucion_id"
    pago_cliente |o--o{ documento_adjunto : "pago_id"
    pago_cliente |o--o{ movimiento_credito : "pago_id"
    producto ||--o{ unidad_cliente_producto : "producto_id"
    unidad_cliente ||--o{ unidad_cliente_producto : "unidad_id"
    venta |o--o{ movimiento_credito : "venta_id"
    venta ||--o{ devolucion_credito : "venta_id"
    cliente {
        integer id PK
        char ruc
        varchar razon_social
        varchar direccion
        varchar telefono
        varchar email
        numeric limite_credito
        numeric saldo_pendiente
        bool activo
        varchar estado_linea
        varchar estado_motivo
        integer estado_por FK
        timestamptz estado_desde
        bool estado_por_sistema
    }
    unidad_cliente {
        integer id PK
        integer cliente_id FK
        varchar placa
        varchar descripcion
        bool activa
        numeric tope_por_carga
        numeric tope_por_dia
    }
    unidad_cliente_producto {
        integer unidad_id PK,FK
        integer producto_id PK,FK
    }
    movimiento_credito {
        bigint id PK
        integer cliente_id FK
        date periodo
        varchar tipo
        numeric monto
        bigint venta_id FK
        integer pago_id FK
        timestamptz fecha
        integer registrado_por FK
    }
    pago_cliente {
        integer id PK
        integer cliente_id FK
        timestamptz fecha_hora
        numeric monto
        varchar medio_pago
        varchar referencia
        integer registrado_por FK
        varchar observacion
        bool anulado
        varchar anulado_motivo
        integer anulado_por FK
        timestamptz anulado_en
        uuid uuid
    }
    devolucion_credito {
        integer id PK
        integer cliente_id FK
        bigint venta_id FK
        numeric monto
        varchar estado
        timestamptz creada_en
        varchar medio_pago
        varchar referencia
        timestamptz devuelta_en
        integer registrada_por FK
    }
    documento_adjunto {
        integer id PK
        integer pago_id FK
        integer devolucion_id FK
        varchar nombre
        varchar tipo_contenido
        bytea contenido
        integer subido_por FK
        timestamptz subido_en
    }
    historial_linea_credito {
        integer id PK
        integer cliente_id FK
        varchar estado_anterior
        varchar estado_nuevo
        numeric limite_anterior
        numeric limite_nuevo
        varchar motivo
        integer por FK
        timestamptz en
    }
    corte_credito {
        date mes PK
        timestamptz ejecutado_en
    }
```

| Tabla | Qué guarda |
|---|---|
| `cliente` | Empresas clientes (por RUC) con su línea de crédito, su deuda y el estado de la línea. |
| `unidad_cliente` | Placas autorizadas de cada empresa, con topes por carga y por día. |
| `unidad_cliente_producto` | Combustibles permitidos para una unidad. Si no tiene filas, puede cargar todos. |
| `movimiento_credito` | Libro de la cuenta de crédito por periodo mensual: saldo inicial, consumos, anulaciones, pagos y devoluciones. |
| `pago_cliente` | Pagos de una empresa a su cuenta de crédito. Se aplican al mes más antiguo. |
| `devolucion_credito` | Lo que se le devuelve a la empresa al anular una venta de un mes ya pagado (no hay saldo a favor). |
| `documento_adjunto` | Documentos firmados de un pago o una devolución (PDF, JPG o PNG de hasta 5 MB). |
| `historial_linea_credito` | Cambios de estado y de límite de cada línea de crédito, con motivo y responsable. |
| `corte_credito` | Cortes mensuales ya ejecutados: el corte de cada mes corre una sola vez. |

## Auditoría, IA e integración

Historial de cambios, análisis de la IA y lo que la sede intercambia con el centro y con ms-precios.

Las tablas de otros módulos aparecen sin columnas.

```mermaid
erDiagram
    estacion |o--o{ analisis_ia : "estacion_id"
    historial_configuracion {
        bigint id PK
        timestamptz fecha_hora
        integer usuario_id FK
        varchar entidad
        integer entidad_id
        varchar accion
        varchar descripcion
        jsonb antes
        jsonb despues
    }
    analisis_ia {
        bigint id PK
        varchar tipo_periodo
        varchar periodo
        smallint estacion_id FK
        text resumen
        jsonb hallazgos
        varchar modelo
        timestamptz creado_en
        integer creado_por FK
    }
    evento_salida {
        bigint id PK
        varchar tabla
        bigint fila_id
        bool borrada
        timestamptz creado_en
        timestamptz enviado_en
        varchar error
    }
    sincronizacion_central {
        smallint id PK
        bool activa
        timestamptz carga_inicial_en
        bigint lote
        timestamptz ultimo_envio_en
    }
    orden_del_centro {
        bigint id PK
        varchar tipo
        varchar resultado
        timestamptz ejecutada_en
        timestamptz confirmada_en
    }
    sincronizacion_precios {
        smallint id PK
        bigint version
        timestamptz actualizado_en
    }
```

| Tabla | Qué guarda |
|---|---|
| `historial_configuracion` | Cada alta, cambio o eliminación de la configuración, con el estado antes y después. |
| `analisis_ia` | Análisis de la IA sobre los reportes. Solo los escribe la cuenta REPORTES, después de que Spring verifica sus cifras. |
| `evento_salida` | Bandeja de salida hacia el centro: cada cambio relevante se anota en la misma transacción y se envía por lotes. |
| `sincronizacion_central` | Estado del envío al centro (una sola fila): si está activo, la carga inicial y el último lote. |
| `orden_del_centro` | Órdenes del centro que la sede ya ejecutó (por ejemplo, bloquear), para no repetirlas. |
| `sincronizacion_precios` | Hasta qué versión de ms-precios aplicó la sede sus precios (una sola fila). |

# Base del centro (ms-central)

Lo que es de toda la empresa en ms-central.

```mermaid
erDiagram
    sede ||--o{ orden : "sede_id"
    dueno {
        integer id PK
        varchar username
        varchar nombre
        varchar password_hash
        bool activo
        smallint intentos_fallidos
        timestamptz bloqueado_hasta
        timestamptz creado_en
    }
    orden {
        bigint id PK
        smallint sede_id FK
        varchar tipo
        varchar motivo
        timestamptz creada_en
        varchar creada_por
        timestamptz entregada_en
        timestamptz confirmada_en
        varchar resultado
    }
    sede {
        smallint id PK
        varchar codigo
        varchar nombre
        varchar direccion
        char anexo
        smallint numero_serie
        varchar url_publica
        char clave_hash
        bool activa
        bool bloqueada
        varchar bloqueo_motivo
        timestamptz ultimo_latido
        varchar version_api
        timestamptz ultima_venta_en
        integer pendientes_de_envio
        bool bloqueada_informada
        smallint numero_serie_informado
        timestamptz creada_en
        bigint ultimo_lote
        timestamptz ultimo_lote_en
        bigint filas_recibidas
    }
```

## Copia consolidada

Cada tabla del esquema `consolidado` guarda la copia de una tabla de las sedes, con llave `(sede_id, id)`.

| Tabla del centro | Copia de (en cada sede) | Columnas |
|---|---|---|
| `consolidado.comprobante` | `comprobante` | 12 |
| `consolidado.despacho` | `despacho` | 4 |
| `consolidado.estacion` | `estacion` | 6 |
| `consolidado.isla` | `isla` | 5 |
| `consolidado.manguera` | `manguera` | 5 |
| `consolidado.operador` | `operador` | 5 |
| `consolidado.pago_venta` | `pago_venta` | 4 |
| `consolidado.producto` | `producto` | 7 |
| `consolidado.serie_comprobante` | `serie_comprobante` | 4 |
| `consolidado.surtidor` | `surtidor` | 5 |
| `consolidado.tanque` | `tanque` | 14 |
| `consolidado.terminal` | `terminal` | 4 |
| `consolidado.turno` | `turno` | 4 |
| `consolidado.turno_caja` | `turno_caja` | 13 |
| `consolidado.usuario` | `usuario` | 6 |
| `consolidado.venta` | `venta` | 10 |
| `consolidado.venta_detalle` | `venta_detalle` | 6 |

# Base de ms-precios

Cálculo, revisión y publicación del precio de cada combustible en cada sede.

```mermaid
erDiagram
    calculo |o--o{ precio_publicado : "calculo_id"
    lista_petroperu |o--o{ calculo : "lista_id"
    lista_petroperu |o--o{ precio_emergencia : "lista_base_id"
    lista_petroperu ||--o{ valor_lista : "lista_id"
    producto ||--o{ calculo : "producto_id"
    producto ||--o{ fuente_producto : "producto_id"
    producto ||--o{ parametro : "producto_id"
    producto ||--o{ precio_emergencia : "producto_id"
    producto ||--o{ precio_publicado : "producto_id"
    sede ||--o{ calculo : "sede_id"
    sede ||--o{ parametro : "sede_id"
    sede ||--o{ precio_emergencia : "sede_id"
    sede ||--o{ precio_publicado : "sede_id"
    ajuste {
        varchar clave PK
        numeric valor
    }
    calculo {
        bigint id PK
        bigint sede_id FK
        bigint producto_id FK
        bigint lista_id FK
        numeric costo
        numeric precio
        varchar resultado
        text motivo
        timestamptz vigente_desde
        timestamptz creado_en
        bool recalculo
    }
    evento_salida {
        bigint id PK
        bigint version
        varchar tipo
        jsonb datos
        timestamptz creado_en
        timestamptz enviado_en
        integer intentos
        timestamptz proximo_intento
    }
    fuente_producto {
        bigint id PK
        bigint producto_id FK
        varchar tabla
        varchar columna
        varchar unidad
    }
    lista_petroperu {
        bigint id PK
        varchar numero
        varchar url
        timestamptz vigente_desde
        varchar huella
        varchar estado
        timestamptz leida_en
        timestamptz ilegible_desde
    }
    parametro {
        bigint id PK
        bigint sede_id FK
        bigint producto_id FK
        numeric flete
        numeric margen
        numeric margen_minimo
        numeric redondeo
        numeric max_cambio
        numeric max_cambio_dia
        numeric max_salto_lista
        integer actualizado_por
        timestamptz actualizado_en
    }
    precio_emergencia {
        bigint id PK
        bigint sede_id FK
        bigint producto_id FK
        numeric precio
        numeric precio_anterior
        text motivo
        integer creado_por
        timestamptz creado_en
        bigint lista_base_id FK
        bigint version_publicada
        varchar estado
        timestamptz terminado_en
        integer terminado_por
        text terminado_motivo
        bigint version_fin
    }
    precio_publicado {
        bigint id PK
        bigint sede_id FK
        bigint producto_id FK
        numeric precio
        bigint version
        timestamptz vigente_desde
        varchar origen
        bigint calculo_id FK
        integer publicado_por
        text motivo
        timestamptz creado_en
    }
    producto {
        bigint id PK
        varchar codigo
        varchar nombre
        varchar modo
    }
    revision_fuente {
        varchar fuente PK
        timestamptz revisada_en
    }
    sede {
        bigint id PK
        varchar codigo
        varchar nombre
        varchar planta
        bool activa
    }
    senal {
        bigint id PK
        varchar tipo
        numeric valor
        varchar fuente
        timestamptz fecha_dato
        timestamptz leida_en
    }
    valor_lista {
        bigint id PK
        bigint lista_id FK
        varchar tabla
        varchar planta
        varchar columna
        numeric valor
    }
```

| Tabla | Qué guarda |
|---|---|
| `sede` | Sedes a las que ms-precios les calcula precio, con la planta de Petroperú que les corresponde. |
| `producto` | Combustibles con precio calculado (AUTOMATICO) o fijado a mano (MANUAL). |
| `fuente_producto` | Dónde está cada combustible en la lista de Petroperú (tabla, columna y unidad). |
| `lista_petroperu` | Listas de precios de Petroperú leídas (página y PDF), con su huella para no leerlas dos veces. |
| `valor_lista` | Valores leídos de cada lista de Petroperú por planta y columna. |
| `senal` | Señales de mercado: tipo de cambio de compra y venta, Brent y WTI. |
| `parametro` | Parámetros por sede y combustible: flete, margen, redondeo y límites de cambio que usa el revisor. |
| `calculo` | Cada precio calculado (costo + flete + margen) y lo que decidió el revisor automático. |
| `precio_publicado` | Precios publicados por versión global, que las sedes aplican en orden. |
| `precio_emergencia` | Precio manual de emergencia del dueño, con motivo obligatorio, hasta que algo lo reemplace. |
| `evento_salida` | Bandeja de salida hacia las sedes: cada precio publicado se notifica con reintentos. |
| `revision_fuente` | Última revisión sin error de conexión de cada fuente (avisa si pasan 24 h). |
| `ajuste` | Ajustes numéricos generales del servicio (clave y valor). |

