-- Soporte del panorama de precios (revisión de la V6).
-- Las señales se consultan por tipo y por la fecha del dato (o, si no la tiene, la de lectura).
CREATE INDEX senal_por_tipo_y_fecha ON senal (tipo, (coalesce(fecha_dato, leida_en)) DESC);

-- Sin fila en revision_fuente el panorama alerta «Petroperú sin revisar»: una instalación recién migrada parte de
-- ahora, para no alertar en falso hasta que pasen 24 h sin revisar.
INSERT INTO revision_fuente (fuente, revisada_en) VALUES ('PETROPERU', now()) ON CONFLICT (fuente) DO NOTHING;
