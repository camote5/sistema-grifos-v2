-- V9: el GNV se vende por metro cúbico (M3), no por galón.
-- Las columnas de volumen (galones, capacidad_gal, ...) guardan la cantidad en la unidad del
-- producto: galones para los líquidos y m³ para el GNV. Diseño: docs/v2/backend.md, sección 1.
ALTER TABLE producto DROP CONSTRAINT producto_unidad_check;
ALTER TABLE producto ADD CONSTRAINT producto_unidad_check CHECK (unidad IN ('GAL', 'M3', 'UND'));
