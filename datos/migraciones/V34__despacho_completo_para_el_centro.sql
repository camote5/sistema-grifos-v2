-- V34: el centro pronostica el quiebre de stock de toda la empresa (docs/v2/backend.md 4.21). Para eso el despacho
-- que viaja dentro de cada venta lleva también de qué tanque salió, cuántos galones y cuándo. Antes viajaba solo con
-- su manguera (V24). El código de envío no cambia: manda la vista tal como está.
-- Las columnas nuevas van al final (CREATE OR REPLACE no permite otra cosa) y la vista conserva sus permisos.
CREATE OR REPLACE VIEW analitica.despacho AS
    SELECT id, manguera_id, tanque_id, galones, fecha_hora FROM despacho;
