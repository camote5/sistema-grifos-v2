-- V3: caja por operador, ventas desde la terminal y comprobantes electrónicos SUNAT.
-- Diseño: docs/v2/backend.md, secciones 4.3 a 4.6. La API de ventas no existía en la v1, así que
-- venta y comprobante están vacías y comprobante se rehace con el modelo de facturación.

-- ============================================================
-- Caja por operador
-- ============================================================

-- La caja es del operador (se cuadra por persona) y de una estación. La cierra el administrador.
ALTER TABLE turno_caja RENAME COLUMN cajero_id TO operador_id;
ALTER TABLE turno_caja ADD COLUMN estacion_id smallint REFERENCES estacion(id);
UPDATE turno_caja SET estacion_id = (SELECT id FROM estacion WHERE codigo = 'E01');
ALTER TABLE turno_caja ALTER COLUMN estacion_id SET NOT NULL;
ALTER TABLE turno_caja ADD COLUMN cerrado_por int REFERENCES usuario(id);
ALTER TABLE turno_caja ADD COLUMN observacion varchar(200);
CREATE INDEX ix_turno_caja_estacion_fecha ON turno_caja (estacion_id, fecha);

-- ============================================================
-- Ventas
-- ============================================================

-- uuid lo genera la terminal: reenviar la misma venta (doble clic, red lenta) no la duplica.
ALTER TABLE venta ADD COLUMN uuid uuid NOT NULL UNIQUE;
ALTER TABLE venta ADD COLUMN terminal_id int NOT NULL REFERENCES terminal(id);
ALTER TABLE venta ADD COLUMN anulada_en timestamptz;
ALTER TABLE venta ADD COLUMN anulada_por int REFERENCES usuario(id);
ALTER TABLE venta ADD COLUMN motivo_anulacion varchar(200);
ALTER TABLE venta ADD CONSTRAINT venta_anulacion_check
    CHECK ((estado = 'ANULADA') = (anulada_en IS NOT NULL AND anulada_por IS NOT NULL));
CREATE INDEX ix_venta_fecha ON venta (fecha_hora);

-- Billetera digital: Yape, Plin y similares.
ALTER TABLE pago_venta DROP CONSTRAINT pago_venta_medio_pago_check;
ALTER TABLE pago_venta ADD CONSTRAINT pago_venta_medio_pago_check
    CHECK (medio_pago IN ('EFECTIVO', 'TARJETA', 'BILLETERA', 'CREDITO'));

-- ============================================================
-- Comprobantes electrónicos
-- ============================================================

-- Series por estación. Tipos del catálogo 01 de SUNAT: 01 factura, 03 boleta, 07 nota de crédito.
-- Una nota de crédito usa una serie con la misma letra que el comprobante que anula (FC01, BC01).
-- ultimo_numero se incrementa con UPDATE ... RETURNING dentro de la transacción de la venta:
-- la fila queda bloqueada hasta el commit y dos ventas nunca reciben el mismo número.
CREATE TABLE serie_comprobante (
    id            smallserial PRIMARY KEY,
    estacion_id   smallint    NOT NULL REFERENCES estacion(id),
    tipo          char(2)     NOT NULL CHECK (tipo IN ('01', '03', '07')),
    serie         char(4)     NOT NULL UNIQUE,
    ultimo_numero int         NOT NULL DEFAULT 0 CHECK (ultimo_numero BETWEEN 0 AND 99999999),
    activa        boolean     NOT NULL DEFAULT true,
    CHECK ((tipo = '01' AND serie ~ '^F[A-Z0-9]{3}$')
        OR (tipo = '03' AND serie ~ '^B[A-Z0-9]{3}$')
        OR (tipo = '07' AND serie ~ '^[FB][A-Z0-9]{3}$'))
);
CREATE UNIQUE INDEX ux_serie_activa ON serie_comprobante (estacion_id, tipo, left(serie, 1)) WHERE activa;

INSERT INTO serie_comprobante (estacion_id, tipo, serie)
SELECT e.id, s.tipo, s.serie
FROM estacion e CROSS JOIN (VALUES ('01', 'F001'), ('03', 'B001'), ('07', 'FC01'), ('07', 'BC01')) AS s (tipo, serie)
WHERE e.codigo = 'E01';

DROP TABLE comprobante;

-- Nunca se borra ni se edita su contenido: solo avanza su estado de envío. Se anula con una nota
-- de crédito (tipo 07, comprobante_ref_id). Montos congelados al emitir. cliente_tipo_doc sigue el
-- catálogo 06 de SUNAT: '-' sin documento, 1 DNI, 4 carné de extranjería, 6 RUC, 7 pasaporte.
CREATE TABLE comprobante (
    id                 bigserial     PRIMARY KEY,
    venta_id           bigint        NOT NULL REFERENCES venta(id),
    serie_id           smallint      NOT NULL REFERENCES serie_comprobante(id),
    tipo               char(2)       NOT NULL CHECK (tipo IN ('01', '03', '07')),
    serie              char(4)       NOT NULL,
    numero             int           NOT NULL CHECK (numero BETWEEN 1 AND 99999999),
    fecha_emision      timestamptz   NOT NULL,
    cliente_tipo_doc   char(1)       NOT NULL CHECK (cliente_tipo_doc IN ('-', '1', '4', '6', '7')),
    cliente_num_doc    varchar(15),
    cliente_nombre     varchar(150),
    cliente_direccion  varchar(200),
    gravada            numeric(12,2) NOT NULL CHECK (gravada >= 0),
    igv                numeric(12,2) NOT NULL CHECK (igv >= 0),
    total              numeric(12,2) NOT NULL CHECK (total > 0),
    comprobante_ref_id bigint        REFERENCES comprobante(id),
    motivo_codigo      char(2),
    motivo_descripcion varchar(200),
    estado             varchar(10)   NOT NULL DEFAULT 'PENDIENTE'
        CHECK (estado IN ('PENDIENTE', 'ENVIADO', 'ACEPTADO', 'OBSERVADO', 'RECHAZADO', 'ANULADO')),
    intentos           smallint      NOT NULL DEFAULT 0,
    proximo_intento    timestamptz   NOT NULL DEFAULT now(),
    enviado_en         timestamptz,
    respondido_en      timestamptz,
    codigo_respuesta   varchar(10),
    mensaje_respuesta  text,
    hash               varchar(100),
    qr                 text,
    enlace_pdf         text,
    enlace_xml         text,
    enlace_cdr         text,
    creado_por         int           NOT NULL REFERENCES usuario(id),
    UNIQUE (serie_id, numero),
    CHECK (total = gravada + igv),
    CHECK ((tipo = '07') = (comprobante_ref_id IS NOT NULL)),
    CHECK (tipo <> '07' OR motivo_codigo IS NOT NULL),
    CHECK (tipo <> '01' OR cliente_tipo_doc = '6'),
    CHECK (cliente_tipo_doc = '-' OR (cliente_num_doc IS NOT NULL AND cliente_nombre IS NOT NULL))
);
-- Una venta tiene un solo comprobante vigente; uno rechazado puede reemplazarse por otro.
CREATE UNIQUE INDEX ux_comprobante_venta ON comprobante (venta_id)
    WHERE tipo IN ('01', '03') AND estado <> 'RECHAZADO';
-- Un comprobante se anula con una sola nota de crédito.
CREATE UNIQUE INDEX ux_nota_credito_ref ON comprobante (comprobante_ref_id)
    WHERE tipo = '07' AND estado <> 'RECHAZADO';
-- Cola de envío (outbox): solo los que faltan enviar o confirmar.
CREATE INDEX ix_comprobante_cola ON comprobante (proximo_intento) WHERE estado IN ('PENDIENTE', 'ENVIADO');
CREATE INDEX ix_comprobante_fecha ON comprobante (fecha_emision);
