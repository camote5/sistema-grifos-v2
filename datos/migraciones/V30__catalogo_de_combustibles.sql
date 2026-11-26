-- Catálogo oficial de combustibles: una fila por combustible que el grifo puede vender.
-- Los productos COMBUSTIBLE existentes se enlazan por nombre; un combustible enlazado conserva
-- su código y su letra de ramal, y solo cambia su nombre al oficial.

CREATE TABLE combustible (
    clave        varchar(30) PRIMARY KEY,
    codigo       varchar(10) NOT NULL UNIQUE,
    nombre       varchar(60) NOT NULL,
    nombre_corto varchar(20) NOT NULL,
    unidad       varchar(3)  NOT NULL,
    letra_ramal  char(1)     NOT NULL,
    orden        smallint    NOT NULL
);

INSERT INTO combustible (clave, codigo, nombre, nombre_corto, unidad, letra_ramal, orden) VALUES
    ('GLP',                     '001', 'GLP vehicular',           'GLP',              'GAL', 'G', 1),
    ('GASOHOL_REGULAR',         '002', 'Gasohol Regular',         'Regular',          'GAL', 'R', 2),
    ('GASOHOL_PREMIUM',         '003', 'Gasohol Premium',         'Premium',          'GAL', 'P', 3),
    ('GNV',                     '004', 'GNV',                     'GNV',              'M3',  'N', 4),
    ('DIESEL_B5_S50',           '005', 'Diésel B5 S-50',          'Diésel',           'GAL', 'D', 5),
    ('GASOLINA_REGULAR',        '006', 'Gasolina Regular',        'Gasolina Regular', 'GAL', 'E', 6),
    ('GASOLINA_PREMIUM',        '007', 'Gasolina Premium',        'Gasolina Premium', 'GAL', 'X', 7),
    ('DIESEL_B5_S50_ADITIVADO', '008', 'Diésel B5 S-50 aditivado','Diésel Plus',      'GAL', 'M', 8);

ALTER TABLE producto ADD COLUMN combustible_clave varchar(30) REFERENCES combustible(clave);
CREATE UNIQUE INDEX ux_producto_combustible ON producto (combustible_clave) WHERE combustible_clave IS NOT NULL;

-- Enlaza los productos COMBUSTIBLE sin clave según los nombres reconocidos (sin tildes ni mayúsculas
-- y con la misma unidad del catálogo). Por cada clave toma el candidato activo de menor id (si no hay
-- activo, el de menor id) y solo si la clave está libre. Devuelve cuántos enlazó.
CREATE FUNCTION enlazar_combustibles() RETURNS integer LANGUAGE plpgsql AS $$
DECLARE
    v_clave     text;
    v_id        int;
    v_enlazados integer := 0;
BEGIN
    FOR v_clave IN SELECT clave FROM combustible ORDER BY orden LOOP
        CONTINUE WHEN EXISTS (SELECT 1 FROM producto WHERE combustible_clave = v_clave);
        SELECT p.id INTO v_id
        FROM producto p
        JOIN combustible c ON c.clave = v_clave AND c.unidad = p.unidad
        WHERE p.tipo = 'COMBUSTIBLE' AND p.combustible_clave IS NULL
          AND translate(lower(btrim(p.nombre)), 'áéíóúÁÉÍÓÚ', 'aeiouaeiou') = ANY (CASE v_clave
                WHEN 'GLP'              THEN ARRAY['glp', 'glp vehicular']
                WHEN 'GASOHOL_REGULAR'  THEN ARRAY['regular', 'gasohol regular']
                WHEN 'GASOHOL_PREMIUM'  THEN ARRAY['premium', 'gasohol premium']
                WHEN 'GNV'              THEN ARRAY['gnv']
                WHEN 'DIESEL_B5_S50'    THEN ARRAY['diesel b5', 'diesel b5 s-50', 'diesel']
                WHEN 'GASOLINA_REGULAR' THEN ARRAY['gasolina regular']
                WHEN 'GASOLINA_PREMIUM' THEN ARRAY['gasolina premium']
                ELSE ARRAY[]::text[] END)
        ORDER BY p.activo DESC, p.id
        LIMIT 1;
        IF v_id IS NOT NULL THEN
            UPDATE producto SET combustible_clave = v_clave,
                                nombre = (SELECT nombre FROM combustible WHERE clave = v_clave)
            WHERE id = v_id;
            v_enlazados := v_enlazados + 1;
        END IF;
    END LOOP;
    RETURN v_enlazados;
END;
$$;

SELECT enlazar_combustibles();

-- La vista de analítica expone la clave; CREATE OR REPLACE conserva el GRANT SELECT de V24.
CREATE OR REPLACE VIEW analitica.producto AS
    SELECT id, codigo, nombre, unidad, combustible_clave FROM producto;
