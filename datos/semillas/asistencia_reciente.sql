-- Completa la asistencia SIMULADA de una sede desde que terminó su historial simulado hasta hoy, y siembra dos patrones
-- con respuesta conocida para medir los avisos del asistente (docs/v2/backend.md 4.28). El historial simulado se
-- genera hasta un día fijo, pero la programación de turnos sigue: sin esto todo el personal figura faltando.
-- Solo para bases de demostración o de prueba; nunca sobre datos reales.
--
-- Uso (todas las variables son obligatorias; '' = ese patrón no se siembra):
--   psql -v ON_ERROR_STOP=1 -v hasta=2026-11-26 -v falton=carmen.flores -v tardon=jorge.huaman -f asistencia_reciente.sql
--
--   hasta    último día del historial simulado de la sede (las ventanas de 30 días de los patrones terminan ahí)
--   falton   usuario que no asiste a sus turnos desde el día siguiente a «hasta» y, si aún no llega a 3 faltas, recibe
--            turnos programados en días pasados en que no trabajó
--   tardon   usuario que llega tarde en la mitad de sus turnos de los 30 días hasta «hasta» y en todos los recientes
--
-- Es repetible: cada pasada solo agrega la asistencia de los turnos programados que ya terminaron y aún no la tienen.
-- No toca ventas ni cajas: la operación simulada sigue terminando en «hasta».
\set ON_ERROR_STOP on
BEGIN;

CREATE TEMP TABLE persona ON COMMIT DROP AS
    SELECT (SELECT trabajador_id FROM usuario WHERE username = :'falton') AS falton,
           (SELECT trabajador_id FROM usuario WHERE username = :'tardon') AS tardon,
           (SELECT min(registrado_por) FROM programacion_turno) AS registra, :'hasta'::date AS hasta;

-- 1) El «faltón»: si con sus turnos recientes sin asistir no llega a 3 faltas, se le programan turnos de mañana en
--    días pasados en que no trabajó ni estaba programado (así no queda una caja sin su jornada).
INSERT INTO programacion_turno (trabajador_id, fecha, turno_id, registrado_por)
SELECT p.falton, d::date, 1, p.registra
FROM persona p, generate_series(p.hasta - 20, p.hasta - 1, interval '1 day') d
WHERE p.falton IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM programacion_turno x WHERE x.trabajador_id = p.falton AND x.fecha = d::date)
  AND NOT EXISTS (SELECT 1 FROM asistencia a WHERE a.trabajador_id = p.falton AND a.fecha = d::date)
  AND (SELECT count(*) FROM programacion_turno x
       WHERE x.trabajador_id = p.falton AND x.fecha BETWEEN p.hasta - 29 AND (now() AT TIME ZONE 'America/Lima')::date - 1
         AND NOT EXISTS (SELECT 1 FROM asistencia a WHERE a.trabajador_id = x.trabajador_id AND a.fecha = x.fecha)) < 3
ORDER BY d DESC
LIMIT 3
ON CONFLICT (trabajador_id, fecha) DO NOTHING;

-- 2) El «tardón», en lo ya simulado: uno de cada dos de sus turnos programados de los 30 días llega tarde. Siempre los
--    mismos turnos (por su puesto en la ventana) y solo si aún no tenían tardanza: repetirlo no cambia nada.
WITH suyos AS (
    SELECT a.id, row_number() OVER (ORDER BY a.fecha DESC, a.id DESC) AS n
    FROM asistencia a, persona p
    WHERE a.trabajador_id = p.tardon AND a.programada AND a.estado = 'CERRADA' AND a.fecha BETWEEN p.hasta - 29 AND p.hasta
), tarde AS (
    SELECT id, (ARRAY[12, 25, 18, 40, 9])[1 + (n % 5)::int] AS minutos FROM suyos WHERE n % 2 = 1
)
UPDATE asistencia a
SET hora_entrada = a.programado_inicio + make_interval(mins => t.minutos),
    minutos_tardanza = t.minutos, minutos_falta = a.minutos_falta + t.minutos,
    minutos_trabajados = (extract(epoch FROM a.hora_salida - (a.programado_inicio + make_interval(mins => t.minutos))) / 60)::int
FROM tarde t WHERE a.id = t.id AND a.minutos_tardanza = 0;

-- 3) La asistencia de los turnos programados después de «hasta» que ya terminaron y no la tienen. El faltón no asiste;
--    el tardón llega tarde; los demás entran entre 0 y 4 minutos después de la hora (no es tardanza) y salen a su hora.
WITH pendiente AS (
    SELECT g.trabajador_id, g.fecha, g.turno_id,
           (g.fecha + t.hora_inicio) AT TIME ZONE 'America/Lima' AS inicio,
           (g.fecha + t.hora_fin + CASE WHEN t.hora_fin <= t.hora_inicio THEN interval '1 day' ELSE interval '0' END)
               AT TIME ZONE 'America/Lima' AS fin,
           CASE WHEN g.trabajador_id = p.tardon THEN (ARRAY[14, 22, 31, 17])[1 + (extract(doy FROM g.fecha)::int % 4)]
                ELSE (g.trabajador_id * 7 + extract(doy FROM g.fecha)::int) % 5 END AS demora,
           g.trabajador_id = p.tardon AS tarde
    FROM programacion_turno g JOIN turno t ON t.id = g.turno_id, persona p
    WHERE g.fecha > p.hasta AND g.trabajador_id IS DISTINCT FROM p.falton
      AND NOT EXISTS (SELECT 1 FROM asistencia a WHERE a.trabajador_id = g.trabajador_id AND a.fecha = g.fecha)
)
INSERT INTO asistencia (trabajador_id, fecha, turno_id, hora_entrada, hora_salida, programada, programado_inicio,
                        programado_fin, estado, cierre, minutos_trabajados, minutos_extra, minutos_falta, minutos_tardanza)
SELECT trabajador_id, fecha, turno_id, inicio + make_interval(mins => demora), fin, true, inicio, fin, 'CERRADA',
       'TRABAJADOR', (extract(epoch FROM fin - inicio) / 60)::int - demora, 0,
       CASE WHEN tarde THEN demora ELSE 0 END, CASE WHEN tarde THEN demora ELSE 0 END
FROM pendiente WHERE fin <= now();

SELECT (SELECT count(*) FROM asistencia a, persona p WHERE a.fecha > p.hasta) AS asistencias_recientes,
       (SELECT count(*) FROM programacion_turno g, persona p
        WHERE g.fecha BETWEEN p.hasta - 29 AND (now() AT TIME ZONE 'America/Lima')::date - 1
          AND NOT EXISTS (SELECT 1 FROM asistencia a WHERE a.trabajador_id = g.trabajador_id AND a.fecha = g.fecha)) AS faltas_en_30_dias,
       (SELECT count(*) FROM asistencia a, persona p
        WHERE a.trabajador_id = p.tardon AND a.fecha >= p.hasta - 29 AND a.minutos_tardanza > 0) AS tardanzas_del_tardon;
COMMIT;
