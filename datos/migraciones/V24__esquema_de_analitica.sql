-- Esquema de la analítica (docs/v2/backend.md 4.16). El servicio de analítica (Django) solo lee, y
-- solo estas vistas: tienen las columnas que usan los reportes y ninguna sensible (hashes de contraseña
-- y PIN, credenciales y secretos de terminales, intentos de login, XML/CDR, documentos de clientes, DNI).
-- Las vistas corren con los permisos de su dueño: el rol de la analítica no toca ninguna tabla.
--
-- El rol grifo_analitica no entra solo (NOLOGIN): el despliegue crea el usuario con contraseña que lo
-- hereda (CREATE ROLE ... LOGIN IN ROLE grifo_analitica). Flyway no guarda credenciales.

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'grifo_analitica') THEN
        CREATE ROLE grifo_analitica NOLOGIN;
    END IF;
END
$$;

CREATE SCHEMA analitica;

CREATE VIEW analitica.estacion AS SELECT id, codigo, nombre, activo FROM estacion;
CREATE VIEW analitica.usuario AS
    SELECT u.id, u.username, r.codigo AS rol, u.activo FROM usuario u JOIN rol r ON r.id = u.rol_id;
CREATE VIEW analitica.operador AS
    SELECT u.id, u.username, COALESCE(t.nombres || ' ' || t.apellidos, u.username) AS nombre
    FROM usuario u LEFT JOIN trabajador t ON t.id = u.trabajador_id;
CREATE VIEW analitica.terminal AS SELECT id, codigo FROM terminal;
CREATE VIEW analitica.turno AS SELECT id, nombre FROM turno;
CREATE VIEW analitica.turno_caja AS
    SELECT id, estacion_id, operador_id, turno_id, fecha, estado, abierto_en, cerrado_en, efectivo_esperado,
           efectivo_contado, diferencia
    FROM turno_caja;
CREATE VIEW analitica.venta AS
    SELECT id, turno_caja_id, terminal_id, fecha_hora, estado, subtotal, igv, total FROM venta;
CREATE VIEW analitica.venta_detalle AS
    SELECT venta_id, producto_id, despacho_id, cantidad, importe FROM venta_detalle;
CREATE VIEW analitica.pago_venta AS SELECT venta_id, medio_pago, monto FROM pago_venta;
CREATE VIEW analitica.producto AS SELECT id, codigo, nombre, unidad FROM producto;
CREATE VIEW analitica.despacho AS SELECT id, manguera_id FROM despacho;
CREATE VIEW analitica.manguera AS SELECT id, surtidor_id, numero FROM manguera;
CREATE VIEW analitica.surtidor AS SELECT id, isla_id, codigo FROM surtidor;
CREATE VIEW analitica.isla AS SELECT id, estacion_id, codigo FROM isla;
CREATE VIEW analitica.serie_comprobante AS SELECT id, estacion_id FROM serie_comprobante;
CREATE VIEW analitica.comprobante AS
    SELECT id, venta_id, serie_id, tipo, serie, numero, total, estado, fecha_emision, mensaje_respuesta
    FROM comprobante;

REVOKE ALL ON SCHEMA analitica FROM PUBLIC;
GRANT USAGE ON SCHEMA analitica TO grifo_analitica;
GRANT SELECT ON ALL TABLES IN SCHEMA analitica TO grifo_analitica;
