-- V33: contratos del personal (docs/v2/backend.md 4.24). Un trabajador tiene contratos sucesivos que no se cruzan
-- (el servicio lo comprueba con la fila del trabajador bloqueada). La planilla no se guarda: se deduce del tipo.
-- Un contrato no se edita: se termina antes (termino + motivo) y se registra otro; uno mal registrado se anula (deja
-- de contar para cruces, ingreso e historial, pero no se borra). Todo queda en el historial de cambios.
CREATE TABLE contrato_trabajador (
    id             serial       PRIMARY KEY,
    trabajador_id  int          NOT NULL REFERENCES trabajador(id),
    tipo           varchar(20)  NOT NULL CHECK (tipo IN ('INDETERMINADO', 'PLAZO_FIJO', 'TIEMPO_PARCIAL',
                                                         'LOCACION_SERVICIOS', 'PRACTICAS')),
    cargo          varchar(60)  NOT NULL,
    fecha_inicio   date         NOT NULL,
    fecha_fin      date,
    termino        date,
    motivo_termino varchar(200),
    observacion    varchar(200),
    anulado_en     timestamptz,
    anulado_por    int          REFERENCES usuario(id),
    motivo_anulacion varchar(200),
    registrado_por int          NOT NULL REFERENCES usuario(id),
    creado_en      timestamptz  NOT NULL DEFAULT now(),
    CHECK (fecha_fin IS NULL OR fecha_fin >= fecha_inicio),
    CHECK (tipo <> 'INDETERMINADO' OR fecha_fin IS NULL),
    CHECK (tipo IN ('INDETERMINADO', 'TIEMPO_PARCIAL') OR fecha_fin IS NOT NULL),
    CHECK (termino IS NULL OR (termino >= fecha_inicio AND (fecha_fin IS NULL OR termino <= fecha_fin))),
    CHECK ((termino IS NULL) = (motivo_termino IS NULL)),
    CHECK ((anulado_en IS NULL) = (motivo_anulacion IS NULL) AND (anulado_en IS NULL) = (anulado_por IS NULL))
);
CREATE INDEX ix_contrato_trabajador ON contrato_trabajador (trabajador_id, fecha_inicio);

-- Los cambios de contrato quedan en el historial (V10, V17).
ALTER TABLE historial_configuracion DROP CONSTRAINT historial_configuracion_entidad_check;
ALTER TABLE historial_configuracion ADD CONSTRAINT historial_configuracion_entidad_check
    CHECK (entidad IN ('ISLA', 'SURTIDOR', 'MANGUERA', 'TANQUE', 'PRODUCTO', 'PROGRAMA', 'CONTRATO'));
