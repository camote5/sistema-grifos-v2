-- V32: la analítica pronostica el consumo de cada tanque (docs/v2/backend.md 4.16). Para eso necesita cuánto salió de
-- cada tanque y cuándo. Es una vista aparte: «analitica.despacho» viaja al centro tal como está (V31) y no se toca.
-- El tanque es el que la manguera tenía al venderse (despacho.tanque_id, V15): reasignar una manguera no cambia el pasado.
CREATE VIEW analitica.despacho_de_tanque AS
    SELECT id, tanque_id, fecha_hora, galones FROM despacho;
GRANT SELECT ON analitica.despacho_de_tanque TO grifo_analitica;

-- El pronóstico suma por tanque y día: sin este índice recorrería todos los despachos de la sede.
CREATE INDEX despacho_tanque_fecha ON despacho (tanque_id, fecha_hora);
