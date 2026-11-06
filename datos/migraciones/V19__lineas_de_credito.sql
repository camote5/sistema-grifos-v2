-- Líneas de crédito para empresas clientes (docs/superpowers/specs/2026-11-06-lineas-de-credito-design.md).
-- Período = mes calendario en hora de Lima, representado por su día 1. La deuda de cada período sale del
-- libro movimiento_credito; cliente.saldo_pendiente sigue siendo la deuda total.

-- Estado de la línea: ACTIVA, SUSPENDIDA (temporal: manual o por falta de pago) o DESHABILITADA.
ALTER TABLE cliente
    ADD COLUMN estado_linea       varchar(13)  NOT NULL DEFAULT 'ACTIVA'
        CHECK (estado_linea IN ('ACTIVA', 'SUSPENDIDA', 'DESHABILITADA')),
    ADD COLUMN estado_motivo      varchar(200),
    ADD COLUMN estado_por         int          REFERENCES usuario(id),
    ADD COLUMN estado_desde       timestamptz  NOT NULL DEFAULT now(),
    ADD COLUMN estado_por_sistema boolean      NOT NULL DEFAULT false;
-- Anular un pago puede dejar la deuda sobre el límite (el disponible queda en 0).
ALTER TABLE cliente DROP CONSTRAINT cliente_check;

-- Padrón de unidades autorizadas por empresa, con sus límites (opcionales).
CREATE TABLE unidad_cliente (
    id             serial        PRIMARY KEY,
    cliente_id     int           NOT NULL REFERENCES cliente(id),
    placa          varchar(7)    NOT NULL CHECK (placa ~ '^[A-Z0-9]{6,7}$'),
    descripcion    varchar(100),
    activa         boolean       NOT NULL DEFAULT true,
    tope_por_carga numeric(12,2) CHECK (tope_por_carga > 0),
    tope_por_dia   numeric(12,2) CHECK (tope_por_dia > 0),
    UNIQUE (cliente_id, placa)
);
-- Combustibles permitidos de una unidad; sin filas, todos.
CREATE TABLE unidad_cliente_producto (
    unidad_id   int NOT NULL REFERENCES unidad_cliente(id),
    producto_id int NOT NULL REFERENCES producto(id),
    PRIMARY KEY (unidad_id, producto_id)
);

-- La unidad y el kilometraje de cada carga de una empresa con línea.
ALTER TABLE venta
    ADD COLUMN unidad_id   int REFERENCES unidad_cliente(id),
    ADD COLUMN kilometraje int CHECK (kilometraje >= 0);

-- Cobranzas del administrador (tabla de V1): no se editan ni se borran; se anulan con motivo.
ALTER TABLE pago_cliente
    ADD COLUMN observacion    varchar(200),
    ADD COLUMN anulado        boolean     NOT NULL DEFAULT false,
    ADD COLUMN anulado_motivo varchar(200),
    ADD COLUMN anulado_por    int         REFERENCES usuario(id),
    ADD COLUMN anulado_en     timestamptz;
ALTER TABLE pago_cliente DROP CONSTRAINT pago_cliente_medio_pago_check;
ALTER TABLE pago_cliente ADD CONSTRAINT pago_cliente_medio_pago_check
    CHECK (medio_pago IN ('EFECTIVO', 'TARJETA', 'TRANSFERENCIA', 'BILLETERA', 'DEPOSITO'));

-- Libro de movimientos por período.
CREATE TABLE movimiento_credito (
    id             bigserial     PRIMARY KEY,
    cliente_id     int           NOT NULL REFERENCES cliente(id),
    periodo        date          NOT NULL CHECK (extract(day FROM periodo) = 1),
    tipo           varchar(15)   NOT NULL
        CHECK (tipo IN ('SALDO_INICIAL', 'CONSUMO', 'ANULACION', 'PAGO', 'ANULACION_PAGO')),
    monto          numeric(12,2) NOT NULL CHECK (monto > 0),
    venta_id       bigint        REFERENCES venta(id),
    pago_id        int           REFERENCES pago_cliente(id),
    fecha          timestamptz   NOT NULL,
    registrado_por int           REFERENCES usuario(id)
);
CREATE INDEX ix_movimiento_credito_cliente ON movimiento_credito (cliente_id, periodo);

-- Lo que se le devuelve a la empresa al anular una venta de un período ya pagado (no hay saldo a favor).
CREATE TABLE devolucion_credito (
    id             serial        PRIMARY KEY,
    cliente_id     int           NOT NULL REFERENCES cliente(id),
    venta_id       bigint        NOT NULL REFERENCES venta(id),
    monto          numeric(12,2) NOT NULL CHECK (monto > 0),
    estado         varchar(10)   NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE', 'REGISTRADA')),
    creada_en      timestamptz   NOT NULL,
    medio_pago     varchar(15),
    referencia     varchar(50),
    devuelta_en    timestamptz,
    registrada_por int           REFERENCES usuario(id)
);

-- Documentos firmados de un pago o de una devolución (PDF, JPG o PNG de hasta 5 MB).
CREATE TABLE documento_adjunto (
    id             serial       PRIMARY KEY,
    pago_id        int          REFERENCES pago_cliente(id),
    devolucion_id  int          REFERENCES devolucion_credito(id),
    nombre         varchar(150) NOT NULL,
    tipo_contenido varchar(30)  NOT NULL,
    contenido      bytea        NOT NULL,
    subido_por     int          NOT NULL REFERENCES usuario(id),
    subido_en      timestamptz  NOT NULL,
    CHECK ((pago_id IS NULL) <> (devolucion_id IS NULL))
);

-- Historial de la línea: estados y límites. por NULL = el sistema.
CREATE TABLE historial_linea_credito (
    id              serial        PRIMARY KEY,
    cliente_id      int           NOT NULL REFERENCES cliente(id),
    estado_anterior varchar(13),
    estado_nuevo    varchar(13),
    limite_anterior numeric(12,2),
    limite_nuevo    numeric(12,2),
    motivo          varchar(200)  NOT NULL,
    por             int           REFERENCES usuario(id),
    en              timestamptz   NOT NULL
);

-- Cortes mensuales ejecutados: el corte de un mes corre una sola vez.
CREATE TABLE corte_credito (
    mes          date        PRIMARY KEY CHECK (extract(day FROM mes) = 1),
    ejecutado_en timestamptz NOT NULL
);

-- La deuda que ya existía queda como saldo inicial del mes del despliegue.
INSERT INTO movimiento_credito (cliente_id, periodo, tipo, monto, fecha)
SELECT id, date_trunc('month', now() AT TIME ZONE 'America/Lima')::date, 'SALDO_INICIAL', saldo_pendiente, now()
FROM cliente WHERE saldo_pendiente > 0;
