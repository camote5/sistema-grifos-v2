-- Precio manual de emergencia (el dueño es la última instancia): cualquier combustible, con motivo y auditoría.
ALTER TABLE precio_publicado DROP CONSTRAINT precio_publicado_origen_check;
ALTER TABLE precio_publicado ALTER COLUMN origen TYPE varchar(20);
ALTER TABLE precio_publicado ADD CONSTRAINT precio_publicado_origen_check
    CHECK (origen IN ('AUTOMATICO', 'MANUAL', 'FORZADO', 'MANUAL_EMERGENCIA'));

-- Desde cuándo una lista está ilegible (leida_en cambia con cada reintento).
ALTER TABLE lista_petroperu ADD COLUMN ilegible_desde timestamptz;
UPDATE lista_petroperu SET ilegible_desde = leida_en WHERE estado = 'ILEGIBLE';

-- VIGENTE hasta que llegue una lista nueva que pase el revisor (REANUDADO), el dueño la libere (LIBERADO), otra
-- emergencia la reemplace (REEMPLAZADO) o un precio manual/forzado del dueño la termine (LIBERADO).
CREATE TABLE precio_emergencia (
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sede_id           bigint        NOT NULL REFERENCES sede (id),
    producto_id       bigint        NOT NULL REFERENCES producto (id),
    precio            numeric(10,2) NOT NULL CHECK (precio > 0),
    precio_anterior   numeric(10,2),
    motivo            text          NOT NULL,
    creado_por        integer,
    creado_en         timestamptz   NOT NULL DEFAULT now(),
    lista_base_id     bigint        REFERENCES lista_petroperu (id),
    version_publicada bigint,
    estado            varchar(12)   NOT NULL DEFAULT 'VIGENTE'
                      CHECK (estado IN ('VIGENTE', 'REANUDADO', 'LIBERADO', 'REEMPLAZADO')),
    terminado_en      timestamptz,
    terminado_por     integer,
    terminado_motivo  text,
    version_fin       bigint
);
CREATE UNIQUE INDEX precio_emergencia_vigente ON precio_emergencia (sede_id, producto_id) WHERE estado = 'VIGENTE';
