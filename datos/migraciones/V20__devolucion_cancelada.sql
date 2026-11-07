-- Una devolución pendiente se cancela si se anula el pago que la sostenía: la venta anulada vuelve a bajar
-- la deuda de su mes (docs/v2/backend.md 4.15).
ALTER TABLE devolucion_credito DROP CONSTRAINT devolucion_credito_estado_check;
ALTER TABLE devolucion_credito ADD CONSTRAINT devolucion_credito_estado_check
    CHECK (estado IN ('PENDIENTE', 'REGISTRADA', 'CANCELADA'));
