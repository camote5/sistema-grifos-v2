-- V11: los combustibles se venden por galón (GAL), litro (L) o metro cúbico (M3, GNV); UND es
-- para la tienda. Un tanque mide capacidad, niveles y stock en la unidad de su combustible.
-- Diseño: docs/v2/backend.md, sección 1.
ALTER TABLE producto DROP CONSTRAINT producto_unidad_check;
ALTER TABLE producto ADD CONSTRAINT producto_unidad_check CHECK (unidad IN ('GAL', 'L', 'M3', 'UND'));
