-- V5: entrega de caja por el operador y bloqueo remoto de una estación (docs/v2/backend.md 4.6 y 4.8).

-- El operador termina su turno entregando la caja con el efectivo que declara; desde ahí ya no
-- vende. El administrador cuenta y la cierra. Una caja también puede cerrarse sin entrega.
ALTER TABLE turno_caja DROP CONSTRAINT turno_caja_estado_check;
ALTER TABLE turno_caja ADD CONSTRAINT turno_caja_estado_check
    CHECK (estado IN ('ABIERTO', 'ENTREGADO', 'CERRADO'));
ALTER TABLE turno_caja ADD COLUMN efectivo_declarado numeric(12,2) CHECK (efectivo_declarado >= 0);
ALTER TABLE turno_caja ADD COLUMN entregado_en timestamptz;
ALTER TABLE turno_caja ADD CONSTRAINT turno_caja_entrega_check
    CHECK ((entregado_en IS NULL) = (efectivo_declarado IS NULL));

-- Bloqueo remoto: el dueño o el administrador detienen las ventas de una estación (emergencia).
ALTER TABLE estacion ADD COLUMN bloqueada boolean NOT NULL DEFAULT false;
ALTER TABLE estacion ADD COLUMN bloqueo_motivo varchar(200);
ALTER TABLE estacion ADD COLUMN bloqueada_en timestamptz;
ALTER TABLE estacion ADD COLUMN bloqueada_por int REFERENCES usuario(id);
ALTER TABLE estacion ADD CONSTRAINT estacion_bloqueo_check
    CHECK (NOT bloqueada OR (bloqueada_en IS NOT NULL AND bloqueada_por IS NOT NULL AND bloqueo_motivo IS NOT NULL));
