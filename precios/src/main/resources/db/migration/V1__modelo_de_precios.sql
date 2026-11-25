-- Modelo de ms-precios (base propia grifo_precios). Dinero en numeric: valores de lista (10,4), precios (10,2).

CREATE TABLE sede (
    id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    codigo  varchar(10)  NOT NULL UNIQUE,
    nombre  varchar(100) NOT NULL,
    planta  varchar(60)  NOT NULL,
    activa  boolean      NOT NULL DEFAULT true
);

CREATE TABLE producto (
    id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    codigo  varchar(10)  NOT NULL UNIQUE,
    nombre  varchar(60)  NOT NULL,
    modo    varchar(12)  NOT NULL CHECK (modo IN ('AUTOMATICO', 'MANUAL'))
);

CREATE TABLE fuente_producto (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    producto_id  bigint      NOT NULL UNIQUE REFERENCES producto (id),
    tabla        varchar(20) NOT NULL CHECK (tabla IN ('PAGINA_1', 'AMAZONIA', 'ADENDA_1', 'ADENDA_2')),
    columna      varchar(80) NOT NULL,
    unidad       varchar(3)  NOT NULL CHECK (unidad IN ('GAL', 'KG'))
);

CREATE TABLE parametro (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sede_id          bigint        NOT NULL REFERENCES sede (id),
    producto_id      bigint        NOT NULL REFERENCES producto (id),
    flete            numeric(10,2) NOT NULL CHECK (flete >= 0),
    margen           numeric(10,2) NOT NULL CHECK (margen >= 0),
    margen_minimo    numeric(10,2) NOT NULL CHECK (margen_minimo >= 0),
    redondeo         numeric(4,2)  NOT NULL CHECK (redondeo > 0),
    max_cambio       numeric(10,2) NOT NULL CHECK (max_cambio >= 0),
    max_cambio_dia   numeric(10,2) NOT NULL CHECK (max_cambio_dia >= 0),
    max_salto_lista  numeric(5,2)  NOT NULL CHECK (max_salto_lista >= 0),
    actualizado_por  integer,
    actualizado_en   timestamptz   NOT NULL DEFAULT now(),
    UNIQUE (sede_id, producto_id)
);

CREATE TABLE ajuste (
    clave  varchar(40)   PRIMARY KEY,
    valor  numeric(10,4) NOT NULL
);

CREATE TABLE lista_petroperu (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    numero         varchar(30),
    url            varchar(500) NOT NULL UNIQUE,
    vigente_desde  timestamptz,
    huella         varchar(64)  NOT NULL UNIQUE,
    estado         varchar(10)  NOT NULL CHECK (estado IN ('LEIDA', 'ILEGIBLE')),
    leida_en       timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE valor_lista (
    id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    lista_id  bigint        NOT NULL REFERENCES lista_petroperu (id),
    tabla     varchar(20)   NOT NULL,
    planta    varchar(60)   NOT NULL,
    columna   varchar(80)   NOT NULL,
    valor     numeric(10,4) NOT NULL
);
CREATE INDEX valor_lista_por_lista ON valor_lista (lista_id, tabla, planta);

CREATE TABLE senal (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tipo        varchar(10)   NOT NULL CHECK (tipo IN ('TC_COMPRA', 'TC_VENTA', 'BRENT', 'WTI')),
    valor       numeric(20,14) NOT NULL,
    fuente      varchar(20)   NOT NULL,
    fecha_dato  timestamptz,
    leida_en    timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX senal_por_tipo ON senal (tipo, leida_en DESC);

-- PENDIENTE: aprobado por el revisor y esperando su vigencia. PUBLICADO: ya pasó a precio_publicado.
CREATE TABLE calculo (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sede_id        bigint        NOT NULL REFERENCES sede (id),
    producto_id    bigint        NOT NULL REFERENCES producto (id),
    lista_id       bigint        REFERENCES lista_petroperu (id),
    costo          numeric(10,4),
    precio         numeric(10,2),
    resultado      varchar(10)   NOT NULL
                   CHECK (resultado IN ('PENDIENTE', 'APROBADO', 'RETENIDO', 'FORZADO', 'PUBLICADO')),
    motivo         text,
    vigente_desde  timestamptz   NOT NULL,
    creado_en      timestamptz   NOT NULL DEFAULT now(),
    UNIQUE (lista_id, sede_id, producto_id)
);
CREATE INDEX calculo_por_resultado ON calculo (resultado, vigente_desde);

CREATE SEQUENCE version_precios AS bigint START 1;

CREATE TABLE precio_publicado (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sede_id        bigint        NOT NULL REFERENCES sede (id),
    producto_id    bigint        NOT NULL REFERENCES producto (id),
    precio         numeric(10,2) NOT NULL CHECK (precio > 0),
    version        bigint        NOT NULL UNIQUE,
    vigente_desde  timestamptz   NOT NULL,
    origen         varchar(10)   NOT NULL CHECK (origen IN ('AUTOMATICO', 'MANUAL', 'FORZADO')),
    calculo_id     bigint        REFERENCES calculo (id),
    publicado_por  integer,
    motivo         text,
    creado_en      timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX precio_publicado_por_sede_producto ON precio_publicado (sede_id, producto_id, version DESC);

CREATE TABLE evento_salida (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    version     bigint      NOT NULL,
    tipo        varchar(30) NOT NULL CHECK (tipo IN ('PRECIO_PUBLICADO')),
    datos       jsonb       NOT NULL,
    creado_en   timestamptz NOT NULL DEFAULT now(),
    enviado_en  timestamptz,
    intentos    integer     NOT NULL DEFAULT 0
);
CREATE INDEX evento_salida_pendientes ON evento_salida (version) WHERE enviado_en IS NULL;

-- Datos iniciales (spec, "Decisiones mias")
INSERT INTO sede (codigo, nombre, planta) VALUES
    ('E01', 'Estación principal', 'CALLAO'),
    ('E02', 'Sede Norte', 'CALLAO');

INSERT INTO producto (codigo, nombre, modo) VALUES
    ('001', 'GLP', 'AUTOMATICO'),
    ('002', 'Regular', 'AUTOMATICO'),
    ('003', 'Premium', 'AUTOMATICO'),
    ('004', 'GNV', 'MANUAL'),
    ('005', 'Diésel B5', 'AUTOMATICO');

INSERT INTO fuente_producto (producto_id, tabla, columna, unidad)
SELECT p.id, f.tabla, f.columna, f.unidad
FROM (VALUES ('001', 'PAGINA_1', 'GLP', 'KG'),
             ('002', 'ADENDA_1', 'GASOHOL REGULAR', 'GAL'),
             ('003', 'ADENDA_1', 'GASOHOL PREMIUM', 'GAL'),
             ('005', 'ADENDA_1', 'DIESEL B5 UV S-50', 'GAL')) AS f (codigo, tabla, columna, unidad)
JOIN producto p ON p.codigo = f.codigo;

INSERT INTO parametro (sede_id, producto_id, flete, margen, margen_minimo, redondeo,
                       max_cambio, max_cambio_dia, max_salto_lista)
SELECT s.id, p.id, 0.20, 1.50, 0.30, 0.01, 1.00, 1.50, 12
FROM sede s CROSS JOIN producto p
WHERE p.modo = 'AUTOMATICO';

INSERT INTO ajuste (clave, valor) VALUES ('kg_por_galon', 2.0400);
