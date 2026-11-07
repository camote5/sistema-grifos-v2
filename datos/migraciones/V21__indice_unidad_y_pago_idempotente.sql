-- Tope del día por placa sin recorrer todas las ventas: el consumo de una unidad se busca por su índice
-- (docs/v2/backend.md 4.15).
CREATE INDEX ix_venta_unidad_fecha ON venta (unidad_id, fecha_hora);

-- Un pago enviado dos veces (doble clic en el panel) se registra una sola vez: el formulario manda un uuid
-- y la API devuelve el pago que ya lo tiene. Los pagos sin uuid (otros clientes de la API) siguen igual.
ALTER TABLE pago_cliente ADD COLUMN uuid uuid;
CREATE UNIQUE INDEX ux_pago_cliente_uuid ON pago_cliente (uuid) WHERE uuid IS NOT NULL;
