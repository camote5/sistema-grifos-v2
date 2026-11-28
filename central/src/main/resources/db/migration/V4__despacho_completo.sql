-- V4: el despacho llega con su tanque, sus galones y su hora (V34 de la sede), para pronosticar en el centro cuándo se
-- acaba cada tanque de cada sede. Las columnas aceptan nulos: el despacho de una sede sin actualizar sigue entrando
-- solo con su manguera, y lo que ya estaba guardado se rellena cuando la sede reenvía sus ventas.
ALTER TABLE consolidado.despacho
    ADD COLUMN tanque_id BIGINT,
    ADD COLUMN galones NUMERIC(12,3),
    ADD COLUMN fecha_hora TIMESTAMPTZ;

-- La misma forma que tiene en una sede (V32 de la sede), con los ids globales: así el pronóstico de la analítica corre
-- igual sobre la copia del centro. Un despacho que llegó sin tanque no cuenta: no se sabe de dónde salió.
CREATE VIEW analitica.despacho_de_tanque AS
    SELECT analitica.id_global(sede_id, id) AS id, analitica.id_global(sede_id, tanque_id) AS tanque_id, fecha_hora, galones
    FROM consolidado.despacho WHERE tanque_id IS NOT NULL;

-- El pronóstico siempre pide un rango de fechas.
CREATE INDEX despacho_fecha ON consolidado.despacho (fecha_hora);

-- Los permisos de V3 solo cubrieron las vistas que existían entonces.
DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_roles WHERE rolname = 'grifo_analitica_centro') THEN
        GRANT SELECT ON ALL TABLES IN SCHEMA analitica TO grifo_analitica_centro;
    END IF;
END
$$;
