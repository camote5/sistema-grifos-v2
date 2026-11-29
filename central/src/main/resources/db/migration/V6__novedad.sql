-- Las novedades de todas las sedes (docs/v2/backend.md 4.29): llegan en los lotes de la bandeja de salida (4.21) y el
-- dueño las lee con GET /api/v1/novedades. No es una copia del consolidado: cada una se anota una sola vez al llegar y
-- nunca se reemplaza ni se borra por la sede. «numero» es el número creciente del centro con el que se piden; el de la
-- sede es «origen_id». Se conservan 30 días (se borran al anotar otra: el centro no tiene tareas programadas).
CREATE TABLE novedad (
    numero     bigserial   PRIMARY KEY,
    sede_id    smallint    NOT NULL,
    origen_id  bigint      NOT NULL,
    tipo       text        NOT NULL,
    cuando     timestamptz NOT NULL,
    autor      text,
    datos      jsonb       NOT NULL,
    anotada_en timestamptz NOT NULL DEFAULT now(),
    UNIQUE (sede_id, origen_id)
);
CREATE INDEX ix_novedad_cuando ON novedad (cuando);
