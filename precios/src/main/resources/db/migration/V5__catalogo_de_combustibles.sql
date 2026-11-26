-- Catálogo de combustibles: el código del producto pasa a ser la clave estándar del sistema y se agregan tres
-- combustibles. Los productos existentes conservan su id, así que los cálculos, precios publicados y precios de
-- emergencia (que apuntan al id) no cambian.
ALTER TABLE producto ALTER COLUMN codigo TYPE varchar(30);

UPDATE producto SET codigo = 'GLP', nombre = 'GLP vehicular' WHERE codigo = '001';
UPDATE producto SET codigo = 'GASOHOL_REGULAR', nombre = 'Gasohol Regular' WHERE codigo = '002';
UPDATE producto SET codigo = 'GASOHOL_PREMIUM', nombre = 'Gasohol Premium' WHERE codigo = '003';
UPDATE producto SET codigo = 'GNV', nombre = 'GNV' WHERE codigo = '004';
UPDATE producto SET codigo = 'DIESEL_B5_S50', nombre = 'Diésel B5 S-50' WHERE codigo = '005';

INSERT INTO producto (codigo, nombre, modo) VALUES
    ('GASOLINA_REGULAR', 'Gasolina Regular', 'AUTOMATICO'),
    ('GASOLINA_PREMIUM', 'Gasolina Premium', 'AUTOMATICO'),
    ('DIESEL_B5_S50_ADITIVADO', 'Diésel B5 S-50 aditivado', 'AUTOMATICO');

-- El aditivado cuesta lo mismo que el diésel: lee la misma columna de la lista (fuente_producto.producto_id es único
-- por producto, no por columna).
INSERT INTO fuente_producto (producto_id, tabla, columna, unidad)
SELECT p.id, f.tabla, f.columna, f.unidad
FROM (VALUES ('GASOLINA_REGULAR', 'PAGINA_1', 'GASOLINA REGULAR', 'GAL'),
             ('GASOLINA_PREMIUM', 'PAGINA_1', 'GASOLINA PREMIUM', 'GAL'),
             ('DIESEL_B5_S50_ADITIVADO', 'ADENDA_1', 'DIESEL B5 UV S-50', 'GAL')) AS f (codigo, tabla, columna, unidad)
JOIN producto p ON p.codigo = f.codigo;

INSERT INTO parametro (sede_id, producto_id, flete, margen, margen_minimo, redondeo,
                       max_cambio, max_cambio_dia, max_salto_lista)
SELECT s.id, p.id, 0.20, 1.50, 0.30, 0.01, 1.00, 1.50, 12
FROM sede s CROSS JOIN producto p
WHERE p.codigo IN ('GASOLINA_REGULAR', 'GASOLINA_PREMIUM', 'DIESEL_B5_S50_ADITIVADO');
