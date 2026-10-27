-- V14: islas y terminales numeradas, y activación de equipos sin cuenta de administrador
-- (docs/v2/backend.md, 4.1). La isla n tiene las terminales 2n−1 y 2n; los números no se mueven.
-- El historial (sesiones, ventas) queda en la terminal; el equipo físico que la ocupa puede cambiar:
-- se activa otra vez y la credencial anterior deja de servir.

ALTER TABLE isla ADD COLUMN numero smallint CHECK (numero BETWEEN 1 AND 20);
ALTER TABLE isla ADD CONSTRAINT isla_estacion_numero_key UNIQUE (estacion_id, numero);
ALTER TABLE terminal ADD COLUMN numero smallint CHECK (numero BETWEEN 1 AND 40);
ALTER TABLE terminal ADD CONSTRAINT terminal_estacion_numero_key UNIQUE (estacion_id, numero);

-- Asegura en la estación las islas 1 a p_hasta (I-01, …) y sus dos terminales cada una (01, 02, …).
-- Si ya existe una isla o terminal con ese código, la adopta: conserva su historial y su credencial.
CREATE FUNCTION asegurar_islas(p_estacion smallint, p_hasta smallint) RETURNS void LANGUAGE plpgsql AS $$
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

SELECT asegurar_islas(id, 6::smallint) FROM estacion;

-- Las terminales sin número (de antes de esta versión) quedan desactivadas, con su historial intacto.
UPDATE terminal SET activo = false WHERE numero IS NULL;

-- Un equipo pide activarse; el administrador aprueba asignándole una terminal y su panel muestra un
-- código que entrega al personal; el equipo lo escribe y recibe la credencial. Solo se guardan
-- hashes. El secreto lo guarda el navegador que pidió: el código solo sirve en ese navegador.
CREATE TABLE solicitud_activacion (
    id             bigserial    PRIMARY KEY,
    referencia     varchar(50)  NOT NULL,
    terminal_id    int          REFERENCES terminal(id),
    secreto_hash   char(64)     NOT NULL UNIQUE,
    codigo_hash    char(64),
    estado         varchar(9)   NOT NULL DEFAULT 'PENDIENTE'
                   CHECK (estado IN ('PENDIENTE', 'APROBADA', 'RECHAZADA', 'USADA', 'ANULADA')),
    intentos       smallint     NOT NULL DEFAULT 0,
    creada_en      timestamptz  NOT NULL DEFAULT now(),
    vence_en       timestamptz  NOT NULL,
    resuelta_por   int          REFERENCES usuario(id),
    resuelta_en    timestamptz,
    motivo_rechazo varchar(200),
    CHECK (estado NOT IN ('APROBADA', 'USADA') OR (terminal_id IS NOT NULL AND codigo_hash IS NOT NULL))
);
CREATE INDEX solicitud_activacion_abiertas ON solicitud_activacion (creada_en) WHERE estado IN ('PENDIENTE', 'APROBADA');
