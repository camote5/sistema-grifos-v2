-- El operador confirmó que una venta igual a la anterior era otra venta (V35 de la sede). La sede la envía con la venta;
-- una sede anterior a esa versión no envía la clave y la venta queda en false (Consolidado la completa al guardar).
ALTER TABLE consolidado.venta ADD COLUMN confirmo_parecida BOOLEAN NOT NULL DEFAULT false;

-- Las mismas columnas de antes y la nueva AL FINAL (CREATE OR REPLACE VIEW no permite otro orden). Los permisos de la
-- vista se conservan: no se vuelve a crear.
CREATE OR REPLACE VIEW analitica.venta AS
    SELECT analitica.id_global(sede_id, id) AS id, analitica.id_global(sede_id, turno_caja_id) AS turno_caja_id,
           analitica.id_global(sede_id, terminal_id) AS terminal_id, fecha_hora, estado, subtotal, igv, total,
           confirmo_parecida
    FROM consolidado.venta;
