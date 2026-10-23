-- V8: DNI y RUC verificados con RENIEC y SUNAT a través de un proveedor de consultas.
-- Diseño: docs/v2/backend.md, sección 4.10.

-- Caché de lo que respondió el proveedor: un documento ya verificado no se vuelve a consultar
-- hasta que vence (DNI 365 días, RUC 30 días; configurable en la API). Solo se guarda lo que
-- necesita el comprobante (Ley 29733): del DNI el nombre; del RUC razón social, dirección fiscal,
-- estado y condición. No se guardan documentos inexistentes.
CREATE TABLE documento_verificado (
    tipo_doc      char(1)      NOT NULL CHECK (tipo_doc IN ('1', '6')),
    numero        varchar(11)  NOT NULL,
    nombre        varchar(150) NOT NULL,
    direccion     varchar(200),
    estado        varchar(30),
    condicion     varchar(30),
    verificado_en timestamptz  NOT NULL,
    fuente        varchar(20)  NOT NULL,
    PRIMARY KEY (tipo_doc, numero),
    CHECK ((tipo_doc = '1' AND numero ~ '^[0-9]{8}$') OR (tipo_doc = '6' AND numero ~ '^[0-9]{11}$')),
    CHECK (tipo_doc = '6' OR (estado IS NULL AND condicion IS NULL))
);

-- Cómo se verificó el documento del cliente al emitir. NULL: no se verifica (sin documento,
-- carné de extranjería, pasaporte o emitido antes de la V8). PENDIENTE: el proveedor no respondió
-- y la boleta salió igual; una tarea lo reintenta. NO_EXISTE: el reintento no lo encontró.
ALTER TABLE comprobante ADD COLUMN cliente_verificacion varchar(10)
    CHECK (cliente_verificacion IN ('VERIFICADO', 'PENDIENTE', 'NO_EXISTE'));
CREATE INDEX ix_comprobante_verificacion_pendiente ON comprobante (fecha_emision)
    WHERE cliente_verificacion = 'PENDIENTE';
