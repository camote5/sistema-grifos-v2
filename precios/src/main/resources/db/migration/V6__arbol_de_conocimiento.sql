-- Umbrales del árbol de conocimiento del pronóstico de la próxima lista (reglas fijas; el dueño puede ajustarlos).
INSERT INTO ajuste (clave, valor) VALUES
    ('arbol.brent_3d_pct', 4),
    ('arbol.tc_7d_pct', 1),
    ('arbol.margen_dias', 1),
    ('arbol.cambio_minimo_pct', 0.5),
    ('arbol.salto_pct', 5),
    ('arbol.repaso_max', 12);

-- Cuándo se revisó por última vez una fuente sin error de conexión (para avisar si lleva más de 24 h sin revisarse).
CREATE TABLE revision_fuente (
    fuente       varchar(20) PRIMARY KEY,
    revisada_en  timestamptz NOT NULL
);
