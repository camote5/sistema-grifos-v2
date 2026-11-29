-- Siembra descuadres de caja con respuesta conocida sobre el historial SIMULADO de una sede, para medir los hallazgos
-- (docs/v2/backend.md 4.27). El historial simulado cuadra todas sus cajas en 0: sin esto no hay nada que detectar.
-- Solo para bases de demostración o de prueba; nunca sobre datos reales.
--
-- Uso (todas las variables son obligatorias; '' = ese patrón no se siembra):
--   psql -v ON_ERROR_STOP=1 -v nuevo=jorge.huaman -v empeora='' -v mejora=raul.castillo -v turno='' -f patrones_de_caja.sql
--
--   nuevo    usuario que descuadra la mitad de sus cierres de los últimos 30 días y antes cuadraba
--   empeora  usuario que descuadraba 1 de cada 3 cierres y ahora 2 de cada 3
--   mejora   usuario que descuadraba la mitad de sus cierres hace 31 a 60 días y ahora cuadra todo
--   turno    nombre del turno (Mañana, Tarde o Noche) en el que descuadran varias personas: los 2 cierres más
--            recientes de cada una, para que ninguna llegue sola a ser un patrón
--
-- Las ventanas se cuentan desde el último cierre de la sede (no desde hoy). Es repetible: antes de sembrar vuelve a 0
-- todo descuadre de esos 60 días. El disparador «al_centro» anota cada caja cambiada para que viaje al centro.
\set ON_ERROR_STOP on
BEGIN;

CREATE TEMP TABLE ancla ON COMMIT DROP AS
    SELECT max(fecha) AS hasta, max(fecha) - 29 AS desde, max(fecha) - 59 AS antes FROM turno_caja WHERE estado <> 'ABIERTO';

UPDATE turno_caja c SET diferencia = 0, efectivo_contado = c.efectivo_esperado
FROM ancla a WHERE c.estado <> 'ABIERTO' AND c.fecha >= a.antes AND c.diferencia <> 0;

-- Cada caja de los 60 días con su puesto (1 = la más reciente) dentro de su operador y ventana, y dentro de su
-- operador, turno y ventana.
CREATE TEMP TABLE caja ON COMMIT DROP AS
    SELECT c.id, u.username, t.nombre AS turno, c.fecha >= a.desde AS actual,
           row_number() OVER (PARTITION BY c.operador_id, c.fecha >= a.desde ORDER BY c.fecha DESC, c.id DESC) AS n,
           row_number() OVER (PARTITION BY c.operador_id, c.turno_id, c.fecha >= a.desde
                              ORDER BY c.fecha DESC, c.id DESC) AS n_turno
    FROM turno_caja c JOIN usuario u ON u.id = c.operador_id JOIN turno t ON t.id = c.turno_id, ancla a
    WHERE c.estado <> 'ABIERTO' AND c.fecha >= a.antes;

CREATE TEMP TABLE cambio (id int PRIMARY KEY, diferencia numeric(12,2) NOT NULL) ON COMMIT DROP;

-- Faltantes que se repiten en ciclo: nunca el mismo monto dos veces seguidas.
CREATE FUNCTION pg_temp.faltante(n bigint, mayor boolean) RETURNS numeric LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE WHEN mayor THEN (ARRAY[-35.00, -18.50, -52.00, -24.00, -41.50])[1 + (n % 5)::int]
                ELSE (ARRAY[-8.00, -14.50, 6.00, -21.00, -11.50])[1 + (n % 5)::int] END $$;

INSERT INTO cambio SELECT id, pg_temp.faltante(n, true) FROM caja
    WHERE username = :'nuevo' AND actual AND n % 2 = 1;
INSERT INTO cambio SELECT id, pg_temp.faltante(n, true) FROM caja
    WHERE username = :'empeora' AND ((actual AND n % 3 <> 0) OR (NOT actual AND n % 3 = 1));
INSERT INTO cambio SELECT id, pg_temp.faltante(n, true) FROM caja
    WHERE username = :'mejora' AND NOT actual AND n % 2 = 1;
INSERT INTO cambio SELECT id, pg_temp.faltante(n_turno + length(username), false) FROM caja
    WHERE turno = :'turno' AND actual AND n_turno <= 2 AND username NOT IN (:'nuevo', :'empeora', :'mejora')
    ON CONFLICT DO NOTHING;

UPDATE turno_caja c SET diferencia = k.diferencia, efectivo_contado = c.efectivo_esperado + k.diferencia
FROM cambio k WHERE c.id = k.id;

SELECT a.desde AS ventana_desde, a.hasta AS ventana_hasta, count(k.id) AS cajas_cambiadas FROM ancla a LEFT JOIN cambio k ON true
GROUP BY 1, 2;
COMMIT;
