-- Precio por estación (ms-precios). precio_producto gana estacion_id (NULL = precio de toda la empresa, el de hoy)
-- y version_precios (la versión de ms-precios que lo trajo; NULL si fue manual). Puede haber un vigente por
-- producto y estación, y uno de toda la empresa. La venta toma el de la estación de su terminal y, si no hay, el
-- de la empresa.
ALTER TABLE precio_producto
    ADD COLUMN estacion_id      smallint REFERENCES estacion (id),
    ADD COLUMN version_precios  bigint;

DROP INDEX ux_precio_vigente;
CREATE UNIQUE INDEX ux_precio_vigente ON precio_producto (producto_id, coalesce(estacion_id, 0))
    WHERE vigente_hasta IS NULL;
CREATE INDEX ix_precio_por_estacion ON precio_producto (producto_id, estacion_id, vigente_desde);

-- Hasta qué versión de ms-precios ya aplicó la API. Una sola fila.
CREATE TABLE sincronizacion_precios (
    id              smallint PRIMARY KEY CHECK (id = 1),
    version         bigint      NOT NULL DEFAULT 0,
    actualizado_en  timestamptz
);
INSERT INTO sincronizacion_precios (id) VALUES (1);

-- Cuenta técnica que figura como quien registró los precios que trae ms-precios. Inactiva y con un hash que no es
-- BCrypt: ninguna clave coincide, nadie puede iniciar sesión con ella.
INSERT INTO usuario (username, password_hash, rol_id, activo)
SELECT 'servicio.precios', '!', r.id, false FROM rol r WHERE r.codigo = 'REPORTES';
