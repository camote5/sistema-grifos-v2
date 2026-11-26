-- El esquema «analitica» del centro: las MISMAS vistas que tiene cada sede (V24 de la celda), pero sobre el modelo
-- consolidado. Así la analítica (Django) usa las mismas consultas en una sede y en el centro.
--
-- Dos sedes numeran igual (las dos tienen la venta 1, la caja 1…). Para que los JOIN por id no mezclen filas de sedes
-- distintas, aquí cada id es único en toda la empresa:  id del centro = sede × 1 000 000 000 000 + id de la sede.
-- La excepción es la estación: en el centro «la estación» es la sede (cada celda tiene una sola), con su id pequeño,
-- que es lo que la analítica recibe en estacionId.

CREATE SCHEMA analitica;

CREATE FUNCTION analitica.id_global(p_sede SMALLINT, p_id BIGINT) RETURNS BIGINT
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
    RETURN p_sede::BIGINT * 1000000000000 + p_id;

CREATE VIEW analitica.estacion AS SELECT id, codigo, nombre, activa AS activo FROM sede;
CREATE VIEW analitica.usuario AS
    SELECT analitica.id_global(sede_id, id) AS id, username, rol, activo FROM consolidado.usuario;
CREATE VIEW analitica.operador AS
    SELECT analitica.id_global(sede_id, id) AS id, username, nombre FROM consolidado.operador;
CREATE VIEW analitica.terminal AS SELECT analitica.id_global(sede_id, id) AS id, codigo FROM consolidado.terminal;
CREATE VIEW analitica.turno AS SELECT analitica.id_global(sede_id, id) AS id, nombre FROM consolidado.turno;
CREATE VIEW analitica.turno_caja AS
    SELECT analitica.id_global(sede_id, id) AS id, sede_id AS estacion_id,
           analitica.id_global(sede_id, operador_id) AS operador_id, analitica.id_global(sede_id, turno_id) AS turno_id,
           fecha, estado, abierto_en, cerrado_en, efectivo_esperado, efectivo_contado, diferencia
    FROM consolidado.turno_caja;
CREATE VIEW analitica.venta AS
    SELECT analitica.id_global(sede_id, id) AS id, analitica.id_global(sede_id, turno_caja_id) AS turno_caja_id,
           analitica.id_global(sede_id, terminal_id) AS terminal_id, fecha_hora, estado, subtotal, igv, total
    FROM consolidado.venta;
CREATE VIEW analitica.venta_detalle AS
    SELECT analitica.id_global(sede_id, venta_id) AS venta_id, analitica.id_global(sede_id, producto_id) AS producto_id,
           analitica.id_global(sede_id, despacho_id) AS despacho_id, cantidad, importe
    FROM consolidado.venta_detalle;
CREATE VIEW analitica.pago_venta AS
    SELECT analitica.id_global(sede_id, venta_id) AS venta_id, medio_pago, monto FROM consolidado.pago_venta;
CREATE VIEW analitica.producto AS
    SELECT analitica.id_global(sede_id, id) AS id, codigo, nombre, unidad, combustible_clave FROM consolidado.producto;
CREATE VIEW analitica.despacho AS
    SELECT analitica.id_global(sede_id, id) AS id, analitica.id_global(sede_id, manguera_id) AS manguera_id
    FROM consolidado.despacho;
CREATE VIEW analitica.manguera AS
    SELECT analitica.id_global(sede_id, id) AS id, analitica.id_global(sede_id, surtidor_id) AS surtidor_id, numero
    FROM consolidado.manguera;
CREATE VIEW analitica.surtidor AS
    SELECT analitica.id_global(sede_id, id) AS id, analitica.id_global(sede_id, isla_id) AS isla_id, codigo
    FROM consolidado.surtidor;
CREATE VIEW analitica.isla AS
    SELECT analitica.id_global(sede_id, id) AS id, sede_id AS estacion_id, codigo FROM consolidado.isla;
CREATE VIEW analitica.serie_comprobante AS
    SELECT analitica.id_global(sede_id, id) AS id, sede_id AS estacion_id FROM consolidado.serie_comprobante;
CREATE VIEW analitica.comprobante AS
    SELECT analitica.id_global(sede_id, id) AS id, analitica.id_global(sede_id, venta_id) AS venta_id,
           analitica.id_global(sede_id, serie_id) AS serie_id, tipo, serie, numero, total, estado, fecha_emision,
           mensaje_respuesta
    FROM consolidado.comprobante;
CREATE VIEW analitica.tanque AS
    SELECT analitica.id_global(sede_id, id) AS id, sede_id AS estacion_id, codigo,
           analitica.id_global(sede_id, producto_id) AS producto_id, capacidad_gal, nivel_minimo_gal,
           nivel_critico_gal, activo, stock_gal, porcentaje, nivel, stock_en
    FROM consolidado.tanque;
-- Para que la analítica compruebe que la cuenta del dueño sigue activa. Sin su contraseña.
CREATE VIEW analitica.dueno AS SELECT id, username, activo FROM dueno;

-- Los JOIN de la analítica van por el id global: estos índices los resuelven sin recorrer la tabla entera.
CREATE INDEX venta_id_global ON consolidado.venta (analitica.id_global(sede_id, id));
CREATE INDEX venta_caja_global ON consolidado.venta (analitica.id_global(sede_id, turno_caja_id));
CREATE INDEX venta_detalle_venta_global ON consolidado.venta_detalle (analitica.id_global(sede_id, venta_id));
CREATE INDEX pago_venta_venta_global ON consolidado.pago_venta (analitica.id_global(sede_id, venta_id));
CREATE INDEX comprobante_venta_global ON consolidado.comprobante (analitica.id_global(sede_id, venta_id));
CREATE INDEX turno_caja_id_global ON consolidado.turno_caja (analitica.id_global(sede_id, id));
CREATE INDEX despacho_id_global ON consolidado.despacho (analitica.id_global(sede_id, id));
-- Todos los reportes filtran por un rango de fechas, con o sin sede: sin estos, cada reporte recorrería la tabla.
CREATE INDEX venta_fecha ON consolidado.venta (fecha_hora);
CREATE INDEX comprobante_fecha ON consolidado.comprobante (fecha_emision);
CREATE INDEX turno_caja_cierre ON consolidado.turno_caja (cerrado_en);

-- El usuario de la analítica solo lee estas vistas (que corren con los permisos de su dueño): no toca ninguna tabla.
-- Su rol es grifo_analitica_centro, DISTINTO del grifo_analitica de una sede: los roles son de todo el servidor de
-- PostgreSQL, y si el centro compartiera servidor con una sede, el usuario de analítica de esa sede no debe poder
-- leer aquí las ventas de toda la empresa.
-- ms-central no tiene permiso para crear roles: lo crea el despliegue. Si ya existe, recibe aquí sus permisos; si se
-- crea después (o una migración posterior agrega vistas), el despliegue los da con estas mismas tres sentencias.
REVOKE ALL ON SCHEMA analitica FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_roles WHERE rolname = 'grifo_analitica_centro') THEN
        GRANT USAGE ON SCHEMA analitica TO grifo_analitica_centro;
        GRANT SELECT ON ALL TABLES IN SCHEMA analitica TO grifo_analitica_centro;
        GRANT EXECUTE ON FUNCTION analitica.id_global(SMALLINT, BIGINT) TO grifo_analitica_centro;
    END IF;
END
$$;
