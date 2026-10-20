-- V6: el estado ENTREGADO (V5) tiene 9 letras y la columna admitía 8.
ALTER TABLE turno_caja ALTER COLUMN estado TYPE varchar(9);
