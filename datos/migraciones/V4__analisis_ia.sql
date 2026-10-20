-- V4: análisis de IA sobre los reportes (docs/v2/backend.md 4.9).
-- Los escribe solo la cuenta de servicio REPORTES, después de que Spring comprueba que cada
-- evidencia citada coincide con el reporte. Uno por periodo y estación: repetirlo lo reemplaza.

CREATE TABLE analisis_ia (
    id            bigserial    PRIMARY KEY,
    tipo_periodo  varchar(7)   NOT NULL CHECK (tipo_periodo IN ('DIARIO', 'SEMANAL', 'MENSUAL')),
    periodo       varchar(10)  NOT NULL,
    estacion_id   smallint     REFERENCES estacion(id),
    resumen       text         NOT NULL,
    hallazgos     jsonb        NOT NULL,
    modelo        varchar(60)  NOT NULL,
    creado_en     timestamptz  NOT NULL DEFAULT now(),
    creado_por    int          NOT NULL REFERENCES usuario(id)
);
CREATE UNIQUE INDEX ux_analisis_periodo ON analisis_ia (tipo_periodo, periodo, COALESCE(estacion_id, 0));
