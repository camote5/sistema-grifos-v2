-- GRIFO-12: modelo entidad-relación inicial del Sistema de Gestión de Grifos.
-- PostgreSQL. Nombres en español y snake_case; montos en soles (numeric 12,2)
-- y volúmenes en galones (numeric 12,3). Diagrama y decisiones: datos/modelo-er.md

-- ============================================================
-- Autenticación y personal
-- ============================================================

CREATE TABLE rol (
    id          smallserial PRIMARY KEY,
    codigo      varchar(20)  NOT NULL UNIQUE,   -- ADMIN, CAJERO, PLAYERO
    nombre      varchar(50)  NOT NULL
);

CREATE TABLE trabajador (
    id          serial PRIMARY KEY,
    dni         char(8)      NOT NULL UNIQUE,
    nombres     varchar(80)  NOT NULL,
    apellidos   varchar(80)  NOT NULL,
    telefono    varchar(15),
    fecha_ingreso date       NOT NULL DEFAULT CURRENT_DATE,
    activo      boolean      NOT NULL DEFAULT true
);

CREATE TABLE usuario (
    id            serial PRIMARY KEY,
    username      varchar(40)  NOT NULL UNIQUE,
    email         varchar(120) UNIQUE,
    password_hash varchar(100) NOT NULL,
    rol_id        smallint     NOT NULL REFERENCES rol(id),
    trabajador_id int          UNIQUE REFERENCES trabajador(id),
    activo        boolean      NOT NULL DEFAULT true,
    creado_en     timestamptz  NOT NULL DEFAULT now()
);

-- Turnos de trabajo del grifo (plantilla): mañana, tarde, noche.
CREATE TABLE turno (
    id          smallserial PRIMARY KEY,
    nombre      varchar(30)  NOT NULL UNIQUE,
    hora_inicio time         NOT NULL,
    hora_fin    time         NOT NULL
);

CREATE TABLE asistencia (
    id            serial PRIMARY KEY,
    trabajador_id int          NOT NULL REFERENCES trabajador(id),
    fecha         date         NOT NULL,
    turno_id      smallint     NOT NULL REFERENCES turno(id),
    hora_entrada  timestamptz,
    hora_salida   timestamptz,
    UNIQUE (trabajador_id, fecha, turno_id),
    CHECK (hora_salida IS NULL OR hora_salida >= hora_entrada)
);

-- ============================================================
-- Combustible e inventario
-- ============================================================

CREATE TABLE producto (
    id          serial PRIMARY KEY,
    codigo      varchar(20)  NOT NULL UNIQUE,
    nombre      varchar(80)  NOT NULL,
    tipo        varchar(12)  NOT NULL CHECK (tipo IN ('COMBUSTIBLE', 'TIENDA')),
    unidad      varchar(5)   NOT NULL CHECK (unidad IN ('GAL', 'UND')),
    activo      boolean      NOT NULL DEFAULT true
);

-- Historial de precios: el vigente es el que tiene vigente_hasta en NULL.
CREATE TABLE precio_producto (
    id             serial PRIMARY KEY,
    producto_id    int           NOT NULL REFERENCES producto(id),
    precio         numeric(10,2) NOT NULL CHECK (precio > 0),
    vigente_desde  timestamptz   NOT NULL DEFAULT now(),
    vigente_hasta  timestamptz,
    registrado_por int           NOT NULL REFERENCES usuario(id),
    CHECK (vigente_hasta IS NULL OR vigente_hasta > vigente_desde)
);
CREATE UNIQUE INDEX ux_precio_vigente ON precio_producto (producto_id) WHERE vigente_hasta IS NULL;

CREATE TABLE tanque (
    id                serial PRIMARY KEY,
    codigo            varchar(20)   NOT NULL UNIQUE,
    producto_id       int           NOT NULL REFERENCES producto(id),
    capacidad_gal     numeric(12,3) NOT NULL CHECK (capacidad_gal > 0),
    nivel_minimo_gal  numeric(12,3) NOT NULL,
    nivel_critico_gal numeric(12,3) NOT NULL,
    activo            boolean       NOT NULL DEFAULT true,
    CHECK (nivel_critico_gal < nivel_minimo_gal AND nivel_minimo_gal < capacidad_gal)
);

-- Medición física o de telemetría. Sirve para mermas (GRIFO-27) y alertas (GRIFO-78).
CREATE TABLE medicion_tanque (
    id          bigserial PRIMARY KEY,
    tanque_id   int           NOT NULL REFERENCES tanque(id),
    fecha_hora  timestamptz   NOT NULL DEFAULT now(),
    volumen_gal numeric(12,3) NOT NULL CHECK (volumen_gal >= 0),
    origen      varchar(12)   NOT NULL CHECK (origen IN ('MANUAL', 'TELEMETRIA')),
    registrado_por int        REFERENCES usuario(id)
);
CREATE INDEX ix_medicion_tanque_fecha ON medicion_tanque (tanque_id, fecha_hora DESC);

CREATE TABLE alerta_tanque (
    id           serial PRIMARY KEY,
    tanque_id    int          NOT NULL REFERENCES tanque(id),
    medicion_id  bigint       NOT NULL REFERENCES medicion_tanque(id),
    nivel        varchar(8)   NOT NULL CHECK (nivel IN ('MINIMO', 'CRITICO')),
    estado       varchar(10)  NOT NULL DEFAULT 'ABIERTA' CHECK (estado IN ('ABIERTA', 'ATENDIDA')),
    creada_en    timestamptz  NOT NULL DEFAULT now(),
    atendida_en  timestamptz,
    atendida_por int          REFERENCES usuario(id)
);

-- ============================================================
-- Proveedores y reabastecimiento
-- ============================================================

CREATE TABLE proveedor (
    id           serial PRIMARY KEY,
    ruc          char(11)     NOT NULL UNIQUE,
    razon_social varchar(150) NOT NULL,
    contacto     varchar(100),
    telefono     varchar(15),
    email        varchar(120),
    activo       boolean      NOT NULL DEFAULT true
);

-- Condiciones que ofrece cada proveedor por combustible (GRIFO-83).
-- Costo total de abastecimiento (GRIFO-85) = precio_galon * galones + costo_transporte.
CREATE TABLE oferta_proveedor (
    id               serial PRIMARY KEY,
    proveedor_id     int           NOT NULL REFERENCES proveedor(id),
    producto_id      int           NOT NULL REFERENCES producto(id),
    precio_galon     numeric(10,4) NOT NULL CHECK (precio_galon > 0),
    costo_transporte numeric(12,2) NOT NULL DEFAULT 0 CHECK (costo_transporte >= 0),
    dias_despacho    smallint      NOT NULL CHECK (dias_despacho >= 0),
    vigente_desde    date          NOT NULL DEFAULT CURRENT_DATE,
    vigente_hasta    date
);

CREATE TABLE orden_compra (
    id               serial PRIMARY KEY,
    proveedor_id     int           NOT NULL REFERENCES proveedor(id),
    oferta_id        int           REFERENCES oferta_proveedor(id),
    producto_id      int           NOT NULL REFERENCES producto(id),
    galones          numeric(12,3) NOT NULL CHECK (galones > 0),
    precio_galon     numeric(10,4) NOT NULL,
    costo_transporte numeric(12,2) NOT NULL DEFAULT 0,
    costo_total      numeric(12,2) NOT NULL,
    estado           varchar(10)   NOT NULL DEFAULT 'BORRADOR'
                     CHECK (estado IN ('BORRADOR', 'APROBADA', 'ENVIADA', 'RECIBIDA', 'ANULADA')),
    creado_por       int           NOT NULL REFERENCES usuario(id),
    creado_en        timestamptz   NOT NULL DEFAULT now(),
    aprobado_por     int           REFERENCES usuario(id),
    aprobado_en      timestamptz
);

-- Ingreso de combustible a un tanque (GRIFO-25).
CREATE TABLE recepcion_cisterna (
    id              serial PRIMARY KEY,
    tanque_id       int           NOT NULL REFERENCES tanque(id),
    orden_compra_id int           REFERENCES orden_compra(id),
    guia_remision   varchar(30)   NOT NULL,
    volumen_gal     numeric(12,3) NOT NULL CHECK (volumen_gal > 0),
    fecha_hora      timestamptz   NOT NULL DEFAULT now(),
    registrado_por  int           NOT NULL REFERENCES usuario(id)
);

-- ============================================================
-- Islas, surtidores y despachos
-- ============================================================

CREATE TABLE isla (
    id      smallserial PRIMARY KEY,
    codigo  varchar(10)  NOT NULL UNIQUE,
    nombre  varchar(50)  NOT NULL,
    activo  boolean      NOT NULL DEFAULT true
);

CREATE TABLE surtidor (
    id      serial PRIMARY KEY,
    isla_id smallint     NOT NULL REFERENCES isla(id),
    codigo  varchar(10)  NOT NULL UNIQUE,
    activo  boolean      NOT NULL DEFAULT true
);

-- Cada manguera sale de un tanque; el producto que despacha es el del tanque.
CREATE TABLE manguera (
    id          serial PRIMARY KEY,
    surtidor_id int       NOT NULL REFERENCES surtidor(id),
    tanque_id   int       NOT NULL REFERENCES tanque(id),
    numero      smallint  NOT NULL,
    activo      boolean   NOT NULL DEFAULT true,
    UNIQUE (surtidor_id, numero)
);

-- Qué playero atiende cada isla en cada turno (GRIFO-59).
CREATE TABLE asignacion_isla (
    id            serial PRIMARY KEY,
    fecha         date      NOT NULL,
    turno_id      smallint  NOT NULL REFERENCES turno(id),
    isla_id       smallint  NOT NULL REFERENCES isla(id),
    trabajador_id int       NOT NULL REFERENCES trabajador(id),
    UNIQUE (fecha, turno_id, isla_id, trabajador_id)
);

-- Lecturas inicial y final del contómetro por turno (GRIFO-32). Se registran por
-- manguera porque cada manguera tiene su propio contómetro.
-- La regla "no menor que la lectura anterior" (GRIFO-33) la valida la API.
CREATE TABLE lectura_contometro (
    id              serial PRIMARY KEY,
    manguera_id     int           NOT NULL REFERENCES manguera(id),
    fecha           date          NOT NULL,
    turno_id        smallint      NOT NULL REFERENCES turno(id),
    lectura_inicial numeric(14,3) NOT NULL CHECK (lectura_inicial >= 0),
    lectura_final   numeric(14,3),
    registrado_por  int           NOT NULL REFERENCES usuario(id),
    UNIQUE (manguera_id, fecha, turno_id),
    CHECK (lectura_final IS NULL OR lectura_final >= lectura_inicial)
);

-- Despacho registrado desde la app móvil. uuid_dispositivo permite reenviar
-- despachos guardados sin conexión sin duplicarlos (GRIFO-40).
CREATE TABLE despacho (
    id               bigserial PRIMARY KEY,
    uuid_dispositivo uuid          NOT NULL UNIQUE,
    manguera_id      int           NOT NULL REFERENCES manguera(id),
    trabajador_id    int           NOT NULL REFERENCES trabajador(id),
    fecha_hora       timestamptz   NOT NULL,
    galones          numeric(12,3) NOT NULL CHECK (galones > 0),
    precio_unitario  numeric(10,2) NOT NULL,
    monto            numeric(12,2) NOT NULL CHECK (monto > 0),
    sincronizado_en  timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX ix_despacho_manguera_fecha ON despacho (manguera_id, fecha_hora);

-- ============================================================
-- Clientes y créditos
-- ============================================================

CREATE TABLE cliente (
    id               serial PRIMARY KEY,
    ruc              char(11)      NOT NULL UNIQUE,
    razon_social     varchar(150)  NOT NULL,
    direccion        varchar(200),
    telefono         varchar(15),
    email            varchar(120),
    limite_credito   numeric(12,2) NOT NULL DEFAULT 0 CHECK (limite_credito >= 0),
    -- Deuda actual. La API la actualiza en la misma transacción que la venta o el pago.
    saldo_pendiente  numeric(12,2) NOT NULL DEFAULT 0 CHECK (saldo_pendiente >= 0),
    activo           boolean       NOT NULL DEFAULT true,
    CHECK (saldo_pendiente <= limite_credito)
);

CREATE TABLE pago_cliente (
    id             serial PRIMARY KEY,
    cliente_id     int           NOT NULL REFERENCES cliente(id),
    fecha_hora     timestamptz   NOT NULL DEFAULT now(),
    monto          numeric(12,2) NOT NULL CHECK (monto > 0),
    medio_pago     varchar(15)   NOT NULL CHECK (medio_pago IN ('EFECTIVO', 'TARJETA', 'TRANSFERENCIA')),
    referencia     varchar(50),
    registrado_por int           NOT NULL REFERENCES usuario(id)
);

-- ============================================================
-- Caja y ventas
-- ============================================================

-- Turno de caja de un cajero, con su arqueo al cierre (GRIFO-48, 49, 51).
CREATE TABLE turno_caja (
    id                serial PRIMARY KEY,
    cajero_id         int           NOT NULL REFERENCES usuario(id),
    turno_id          smallint      NOT NULL REFERENCES turno(id),
    fecha             date          NOT NULL,
    abierto_en        timestamptz   NOT NULL DEFAULT now(),
    cerrado_en        timestamptz,
    monto_inicial     numeric(12,2) NOT NULL CHECK (monto_inicial >= 0),
    efectivo_esperado numeric(12,2),
    efectivo_contado  numeric(12,2),
    diferencia        numeric(12,2),
    estado            varchar(8)    NOT NULL DEFAULT 'ABIERTO' CHECK (estado IN ('ABIERTO', 'CERRADO')),
    CHECK (estado = 'ABIERTO' OR (cerrado_en IS NOT NULL AND efectivo_contado IS NOT NULL))
);
-- Un cajero no puede tener dos turnos de caja abiertos a la vez.
CREATE UNIQUE INDEX ux_turno_caja_abierto ON turno_caja (cajero_id) WHERE estado = 'ABIERTO';

CREATE TABLE movimiento_caja (
    id             serial PRIMARY KEY,
    turno_caja_id  int           NOT NULL REFERENCES turno_caja(id),
    tipo           varchar(7)    NOT NULL CHECK (tipo IN ('INGRESO', 'EGRESO')),
    monto          numeric(12,2) NOT NULL CHECK (monto > 0),
    motivo         varchar(150)  NOT NULL,
    fecha_hora     timestamptz   NOT NULL DEFAULT now(),
    registrado_por int           NOT NULL REFERENCES usuario(id)
);

CREATE TABLE venta (
    id            bigserial PRIMARY KEY,
    turno_caja_id int           NOT NULL REFERENCES turno_caja(id),
    cliente_id    int           REFERENCES cliente(id),
    fecha_hora    timestamptz   NOT NULL DEFAULT now(),
    subtotal      numeric(12,2) NOT NULL,
    igv           numeric(12,2) NOT NULL,
    total         numeric(12,2) NOT NULL CHECK (total >= 0),
    estado        varchar(8)    NOT NULL DEFAULT 'EMITIDA' CHECK (estado IN ('EMITIDA', 'ANULADA')),
    CHECK (total = subtotal + igv)
);
CREATE INDEX ix_venta_turno ON venta (turno_caja_id);
CREATE INDEX ix_venta_cliente_fecha ON venta (cliente_id, fecha_hora) WHERE cliente_id IS NOT NULL;

-- Una línea de combustible apunta a su despacho; un despacho se vende una sola vez.
CREATE TABLE venta_detalle (
    id              bigserial PRIMARY KEY,
    venta_id        bigint        NOT NULL REFERENCES venta(id) ON DELETE CASCADE,
    producto_id     int           NOT NULL REFERENCES producto(id),
    despacho_id     bigint        UNIQUE REFERENCES despacho(id),
    cantidad        numeric(12,3) NOT NULL CHECK (cantidad > 0),
    precio_unitario numeric(10,2) NOT NULL,
    importe         numeric(12,2) NOT NULL
);

-- Una venta puede pagarse con varios medios (GRIFO-50).
CREATE TABLE pago_venta (
    id          bigserial PRIMARY KEY,
    venta_id    bigint        NOT NULL REFERENCES venta(id) ON DELETE CASCADE,
    medio_pago  varchar(10)   NOT NULL CHECK (medio_pago IN ('EFECTIVO', 'TARJETA', 'CREDITO')),
    monto       numeric(12,2) NOT NULL CHECK (monto > 0),
    referencia  varchar(50)
);

CREATE TABLE comprobante (
    id              bigserial PRIMARY KEY,
    venta_id        bigint       NOT NULL UNIQUE REFERENCES venta(id),
    tipo            varchar(12)  NOT NULL CHECK (tipo IN ('BOLETA', 'FACTURA', 'NOTA_VENTA')),
    serie           varchar(4)   NOT NULL,
    numero          int          NOT NULL CHECK (numero > 0),
    documento_cliente varchar(11),
    nombre_cliente  varchar(150),
    emitido_en      timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (tipo, serie, numero)
);

-- ============================================================
-- Datos base
-- ============================================================

INSERT INTO rol (codigo, nombre) VALUES
    ('ADMIN',   'Administrador'),
    ('CAJERO',  'Cajero'),
    ('PLAYERO', 'Playero');

INSERT INTO turno (nombre, hora_inicio, hora_fin) VALUES
    ('Mañana', '06:00', '14:00'),
    ('Tarde',  '14:00', '22:00'),
    ('Noche',  '22:00', '06:00');
