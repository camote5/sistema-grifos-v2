-- V17: cambiar la programación de un día pasado (una falta justificada, docs/v2/backend.md 4.14)
-- queda en el historial de cambios como entidad PROGRAMA; solo el administrador la consulta.
ALTER TABLE historial_configuracion DROP CONSTRAINT historial_configuracion_entidad_check;
ALTER TABLE historial_configuracion ADD CONSTRAINT historial_configuracion_entidad_check
    CHECK (entidad IN ('ISLA', 'SURTIDOR', 'MANGUERA', 'TANQUE', 'PRODUCTO', 'PROGRAMA'));
