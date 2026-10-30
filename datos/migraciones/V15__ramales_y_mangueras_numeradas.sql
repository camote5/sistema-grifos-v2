-- V15: ramales de tanque, surtidores y mangueras numerados, y el tanque en cada despacho
-- (docs/v2/backend.md 4.13). Cadena física: isla → surtidor S<n>-I<isla> → mangueras M-<n>-<isla>
-- (6 números reservados por surtidor) → ramal <letra>-R-<n> → tanque. Surtidores y mangueras son
-- posiciones: si se cambia el equipo, el nuevo adopta sus códigos. Ningún código cambia ni se reutiliza.

-- Letra del combustible en los códigos de ramal: P Premium, R Regular, G GLP, N GNV.
ALTER TABLE producto ADD COLUMN letra_ramal char(1) CHECK (letra_ramal ~ '^[A-Z]$');
CREATE UNIQUE INDEX producto_letra_ramal_key ON producto (letra_ramal) WHERE tipo = 'COMBUSTIBLE';

-- Los combustibles conocidos toman su letra primero; los demás, la inicial de su nombre si está libre,
-- o la primera libre de la A a la Z.
DO $$
DECLARE
    p record;
    v_letra char(1);
BEGIN
    FOR p IN SELECT id, lower(nombre) AS nombre FROM producto WHERE tipo = 'COMBUSTIBLE'
             ORDER BY lower(nombre) ~ 'premium|regular|glp|gnv' DESC, id LOOP
        v_letra := CASE WHEN p.nombre LIKE '%premium%' THEN 'P' WHEN p.nombre LIKE '%regular%' THEN 'R'
                        WHEN p.nombre LIKE '%glp%' THEN 'G' WHEN p.nombre LIKE '%gnv%' THEN 'N' END;
        IF v_letra IS NULL OR EXISTS (SELECT 1 FROM producto WHERE tipo = 'COMBUSTIBLE' AND letra_ramal = v_letra) THEN
            SELECT c.letra INTO v_letra
            FROM (SELECT upper(left(p.nombre, 1)) AS letra, 0 AS orden
                  UNION ALL SELECT chr(65 + i), 1 + i FROM generate_series(0, 25) AS i) AS c
            WHERE c.letra ~ '^[A-Z]$'
              AND NOT EXISTS (SELECT 1 FROM producto WHERE tipo = 'COMBUSTIBLE' AND letra_ramal = c.letra)
            ORDER BY c.orden LIMIT 1;
        END IF;
        UPDATE producto SET letra_ramal = v_letra WHERE id = p.id;
    END LOOP;
END $$;

-- La isla en los códigos: su número, o su código sin «I-» si no es numerada (I-PR → PR).
CREATE FUNCTION codigo_isla_corto(p_isla smallint) RETURNS text LANGUAGE sql STABLE AS $$
    SELECT coalesce(numero::text, regexp_replace(codigo, '^I-', '')) FROM isla WHERE id = p_isla
$$;

DO $$
DECLARE
    v text;
BEGIN
    SELECT i.codigo INTO v FROM surtidor s JOIN isla i ON i.id = s.isla_id GROUP BY i.codigo HAVING count(*) > 9 LIMIT 1;
    IF v IS NOT NULL THEN
        RAISE EXCEPTION 'La isla % tiene más de 9 surtidores', v;
    END IF;
    SELECT s.codigo INTO v FROM manguera m JOIN surtidor s ON s.id = m.surtidor_id GROUP BY s.codigo
    HAVING count(*) > 6 LIMIT 1;
    IF v IS NOT NULL THEN
        RAISE EXCEPTION 'El surtidor % tiene más de 6 mangueras', v;
    END IF;
END $$;

-- Surtidores numerados en la isla por orden de registro: S1-I6, S2-I6…
ALTER TABLE surtidor ALTER COLUMN codigo TYPE varchar(20);
ALTER TABLE surtidor ADD COLUMN numero smallint CHECK (numero BETWEEN 1 AND 9);
UPDATE surtidor SET codigo = '#' || id;
UPDATE surtidor s SET numero = x.n, codigo = 'S' || x.n || '-I' || codigo_isla_corto(s.isla_id)
FROM (SELECT id, row_number() OVER (PARTITION BY isla_id ORDER BY id) AS n FROM surtidor) AS x
WHERE x.id = s.id;
ALTER TABLE surtidor ALTER COLUMN numero SET NOT NULL;
ALTER TABLE surtidor ADD CONSTRAINT surtidor_isla_numero_key UNIQUE (isla_id, numero);

-- Mangueras numeradas en la isla: el surtidor n reserva los números 6(n−1)+1 a 6n.
UPDATE manguera SET numero = -numero;
UPDATE manguera m SET numero = 6 * (s.numero - 1) + x.posicion
FROM (SELECT id, row_number() OVER (PARTITION BY surtidor_id ORDER BY -numero, id) AS posicion FROM manguera) AS x,
     surtidor s
WHERE x.id = m.id AND s.id = m.surtidor_id;
ALTER TABLE manguera ADD CONSTRAINT manguera_numero_check CHECK (numero BETWEEN 1 AND 54);

-- Ramales: salidas de cada tanque, numeradas por combustible en la estación (P-R-1, P-R-2…).
CREATE TABLE ramal (
    id          serial       PRIMARY KEY,
    estacion_id smallint     NOT NULL REFERENCES estacion(id),
    tanque_id   int          NOT NULL REFERENCES tanque(id),
    numero      smallint     NOT NULL CHECK (numero > 0),
    codigo      varchar(10)  NOT NULL,
    activo      boolean      NOT NULL DEFAULT true,
    creado_en   timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ramal_estacion_codigo_key UNIQUE (estacion_id, codigo)
);
CREATE INDEX ramal_tanque ON ramal (tanque_id);

-- Un ramal por cada manguera existente, en orden de tanque y de manguera. La tabla temporal se
-- borra a mano (no ON COMMIT DROP): con psql en autocommit, como en el CI, desaparecería al instante.
CREATE TEMPORARY TABLE ramal_inicial AS
SELECT m.id AS manguera_id, t.id AS tanque_id, t.estacion_id,
       row_number() OVER (PARTITION BY t.estacion_id, t.producto_id ORDER BY t.id, m.id) AS numero,
       coalesce(p.letra_ramal, 'X' || p.id) AS letra
FROM manguera m JOIN tanque t ON t.id = m.tanque_id JOIN producto p ON p.id = t.producto_id;
INSERT INTO ramal (estacion_id, tanque_id, numero, codigo)
SELECT estacion_id, tanque_id, numero, letra || '-R-' || numero FROM ramal_inicial;
ALTER TABLE manguera ADD COLUMN ramal_id int REFERENCES ramal(id);
UPDATE manguera m SET ramal_id = r.id
FROM ramal_inicial ri JOIN ramal r ON r.estacion_id = ri.estacion_id AND r.codigo = ri.letra || '-R-' || ri.numero
WHERE m.id = ri.manguera_id;
DROP TABLE ramal_inicial;
ALTER TABLE manguera ALTER COLUMN ramal_id SET NOT NULL;
-- Un ramal alimenta a lo sumo una manguera activa; desactivar la manguera lo libera.
CREATE UNIQUE INDEX manguera_ramal_activa ON manguera (ramal_id) WHERE activo;

-- manguera.tanque_id queda como copia del tanque de su ramal (lo que vende hoy la manguera).
CREATE FUNCTION manguera_tanque_de_su_ramal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    SELECT tanque_id INTO NEW.tanque_id FROM ramal WHERE id = NEW.ramal_id;
    RETURN NEW;
END $$;
CREATE TRIGGER manguera_tanque BEFORE INSERT OR UPDATE OF ramal_id, tanque_id ON manguera
    FOR EACH ROW EXECUTE FUNCTION manguera_tanque_de_su_ramal();

-- Cada despacho guarda el tanque del que salió: reasignar la manguera no cambia el pasado.
ALTER TABLE despacho ADD COLUMN tanque_id int REFERENCES tanque(id);
UPDATE despacho d SET tanque_id = m.tanque_id FROM manguera m WHERE m.id = d.manguera_id;
ALTER TABLE despacho ALTER COLUMN tanque_id SET NOT NULL;
CREATE INDEX ix_despacho_tanque_fecha ON despacho (tanque_id, fecha_hora);
CREATE FUNCTION despacho_tanque_de_su_manguera() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.tanque_id IS NULL THEN
        SELECT tanque_id INTO NEW.tanque_id FROM manguera WHERE id = NEW.manguera_id;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER despacho_tanque BEFORE INSERT ON despacho
    FOR EACH ROW EXECUTE FUNCTION despacho_tanque_de_su_manguera();

-- Toda isla tiene su surtidor S1, también las que crea asegurar_islas desde ahora.
INSERT INTO surtidor (isla_id, numero, codigo)
SELECT id, 1, 'S1-I' || codigo_isla_corto(id) FROM isla i WHERE NOT EXISTS (SELECT 1 FROM surtidor WHERE isla_id = i.id);

CREATE OR REPLACE FUNCTION asegurar_islas(p_estacion smallint, p_hasta smallint) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    n smallint;
    t smallint;
    v_isla smallint;
BEGIN
    FOR n IN 1..p_hasta LOOP
        INSERT INTO isla (estacion_id, codigo, nombre, numero)
        VALUES (p_estacion, 'I-' || lpad(n::text, 2, '0'), 'Isla ' || n, n)
        ON CONFLICT (estacion_id, codigo) DO UPDATE SET numero = EXCLUDED.numero
        RETURNING id INTO v_isla;
        INSERT INTO surtidor (isla_id, numero, codigo) VALUES (v_isla, 1, 'S1-I' || n) ON CONFLICT DO NOTHING;
        FOR t IN (2 * n - 1)..(2 * n) LOOP
            INSERT INTO terminal (estacion_id, isla_id, codigo, nombre, numero)
            VALUES (p_estacion, v_isla, lpad(t::text, 2, '0'),
                    'Isla ' || n || ' · Terminal ' || CASE WHEN t % 2 = 1 THEN 'A' ELSE 'B' END, t)
            ON CONFLICT (estacion_id, codigo) DO UPDATE
                SET numero = EXCLUDED.numero, isla_id = EXCLUDED.isla_id,
                    -- Una terminal que ya era numerada conserva el nombre que le puso el administrador.
                    nombre = CASE WHEN terminal.numero IS NULL THEN EXCLUDED.nombre ELSE terminal.nombre END;
        END LOOP;
    END LOOP;
END $$;
