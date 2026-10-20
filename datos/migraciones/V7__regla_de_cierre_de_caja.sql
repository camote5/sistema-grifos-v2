-- V7: la regla de la V1 exigía contado y cierre a toda caja que no estuviera ABIERTA. Con el estado
-- ENTREGADO (V5) eso es solo para CERRADO; una caja ENTREGADO debe tener su efectivo declarado.
ALTER TABLE turno_caja DROP CONSTRAINT turno_caja_check;
ALTER TABLE turno_caja ADD CONSTRAINT turno_caja_cierre_check
    CHECK (estado <> 'CERRADO' OR (cerrado_en IS NOT NULL AND efectivo_contado IS NOT NULL));
ALTER TABLE turno_caja ADD CONSTRAINT turno_caja_entregado_check
    CHECK (estado <> 'ENTREGADO' OR entregado_en IS NOT NULL);
