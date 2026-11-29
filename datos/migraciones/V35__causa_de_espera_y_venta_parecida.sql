-- Por qué un comprobante en cola no se entregó a SUNAT (docs/v2/backend.md 4.4): un código fijo que fija el emisor en
-- cada intento fallido y que se limpia al llegar una respuesta definitiva. NULL: todavía no se intentó (o ya se entregó).
ALTER TABLE comprobante ADD COLUMN causa_espera varchar(24);

-- La caja confirmó que esta venta, parecida a otra reciente, es distinta (la usa la detección de ventas duplicadas).
ALTER TABLE venta ADD COLUMN confirmo_parecida boolean NOT NULL DEFAULT false;

-- La vista que lee el centro y la analítica: la columna nueva va al final (CREATE OR REPLACE no reordena).
CREATE OR REPLACE VIEW analitica.venta AS
    SELECT id, turno_caja_id, terminal_id, fecha_hora, estado, subtotal, igv, total, confirmo_parecida FROM venta;
