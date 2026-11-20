-- Detalle de venta por venta_id: lo usan la carga por lotes de GET /ventas y el monitoreo.
CREATE INDEX ix_venta_detalle_venta ON venta_detalle (venta_id);
