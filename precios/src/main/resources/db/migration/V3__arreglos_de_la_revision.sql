-- Un recálculo de un cálculo ya publicado o forzado es un cálculo nuevo: no se reescribe lo que se publicó.
-- La unicidad (lista, sede, producto) rige solo para los cálculos originales de la lista.
ALTER TABLE calculo ADD COLUMN recalculo boolean NOT NULL DEFAULT false;
ALTER TABLE calculo DROP CONSTRAINT calculo_lista_id_sede_id_producto_id_key;
CREATE UNIQUE INDEX calculo_original_por_lista ON calculo (lista_id, sede_id, producto_id) WHERE NOT recalculo;
CREATE INDEX calculo_por_lista_sede_producto ON calculo (lista_id, sede_id, producto_id, id DESC);

-- Un encabezado o una planta más largos no deben hacer fallar el guardado de la lista.
ALTER TABLE valor_lista ALTER COLUMN planta TYPE varchar(200);
ALTER TABLE valor_lista ALTER COLUMN columna TYPE varchar(300);
