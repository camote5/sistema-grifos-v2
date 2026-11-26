-- El modelo consolidado: una copia de solo lectura de lo que pasó en cada sede, con la sede en cada fila.
-- Las celdas lo envían por lotes (POST /api/v1/celdas/eventos) y el centro lo guarda tal cual: las mismas columnas
-- que las vistas del esquema «analitica» de una sede (lo que ya podía leer la analítica: nada sensible).
--
-- Es una copia, no la verdad: la verdad está en la base de cada sede. Por eso no hay claves foráneas entre estas
-- tablas (las filas pueden llegar en cualquier orden) y todo salvo la llave admite NULL (una celda de otra versión
-- puede no enviar una columna). Los tipos son amplios para no depender del tipo exacto de cada sede.

CREATE SCHEMA consolidado;

CREATE TABLE consolidado.estacion (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    codigo TEXT, nombre TEXT, activo BOOLEAN,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.usuario (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    username TEXT, rol TEXT, activo BOOLEAN,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.operador (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    username TEXT, nombre TEXT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.terminal (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    codigo TEXT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.turno (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    nombre TEXT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.turno_caja (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    estacion_id BIGINT, operador_id BIGINT, turno_id BIGINT, fecha DATE, estado TEXT,
    abierto_en TIMESTAMPTZ, cerrado_en TIMESTAMPTZ,
    efectivo_esperado NUMERIC(14,2), efectivo_contado NUMERIC(14,2), diferencia NUMERIC(14,2),
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.venta (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    turno_caja_id BIGINT, terminal_id BIGINT, fecha_hora TIMESTAMPTZ, estado TEXT,
    subtotal NUMERIC(14,2), igv NUMERIC(14,2), total NUMERIC(14,2),
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));
CREATE INDEX venta_por_fecha ON consolidado.venta (sede_id, fecha_hora);
CREATE INDEX venta_por_caja ON consolidado.venta (sede_id, turno_caja_id);

-- Los detalles y los pagos no tienen id propio en la vista: llegan dentro de su venta y se reemplazan con ella.
CREATE TABLE consolidado.venta_detalle (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), venta_id BIGINT NOT NULL,
    producto_id BIGINT, despacho_id BIGINT, cantidad NUMERIC(14,3), importe NUMERIC(14,2));
CREATE INDEX venta_detalle_por_venta ON consolidado.venta_detalle (sede_id, venta_id);

CREATE TABLE consolidado.pago_venta (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), venta_id BIGINT NOT NULL,
    medio_pago TEXT, monto NUMERIC(14,2));
CREATE INDEX pago_venta_por_venta ON consolidado.pago_venta (sede_id, venta_id);

CREATE TABLE consolidado.producto (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    codigo TEXT, nombre TEXT, unidad TEXT, combustible_clave TEXT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.despacho (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    manguera_id BIGINT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.manguera (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    surtidor_id BIGINT, numero INTEGER,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.surtidor (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    isla_id BIGINT, codigo TEXT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.isla (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    estacion_id BIGINT, codigo TEXT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.serie_comprobante (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    estacion_id BIGINT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

CREATE TABLE consolidado.comprobante (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    venta_id BIGINT, serie_id BIGINT, tipo TEXT, serie TEXT, numero BIGINT, total NUMERIC(14,2), estado TEXT,
    fecha_emision TIMESTAMPTZ, mensaje_respuesta TEXT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));
CREATE INDEX comprobante_por_fecha ON consolidado.comprobante (sede_id, fecha_emision);

-- El tanque con su stock teórico a la hora en que la sede lo calculó (stock_en).
CREATE TABLE consolidado.tanque (
    sede_id SMALLINT NOT NULL REFERENCES sede (id), id BIGINT NOT NULL,
    estacion_id BIGINT, codigo TEXT, producto_id BIGINT,
    capacidad_gal NUMERIC(14,3), nivel_minimo_gal NUMERIC(14,3), nivel_critico_gal NUMERIC(14,3), activo BOOLEAN,
    stock_gal NUMERIC(14,3), porcentaje NUMERIC(6,2), nivel TEXT, stock_en TIMESTAMPTZ,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (sede_id, id));

-- Hasta dónde sincronizó cada sede.
ALTER TABLE sede
    ADD COLUMN ultimo_lote     BIGINT,
    ADD COLUMN ultimo_lote_en  TIMESTAMPTZ,
    ADD COLUMN filas_recibidas BIGINT NOT NULL DEFAULT 0;
