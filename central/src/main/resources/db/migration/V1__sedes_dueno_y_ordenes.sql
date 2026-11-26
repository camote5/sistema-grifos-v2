-- ms-central: lo que es de toda la empresa. El registro de sedes (cada una es una celda con su propia API y su
-- propia base), la cuenta del dueño y las órdenes que el dueño le da a una sede.

CREATE TABLE dueno (
    id                SERIAL PRIMARY KEY,
    username          VARCHAR(50)  NOT NULL UNIQUE,
    nombre            VARCHAR(120) NOT NULL,
    password_hash     VARCHAR(100) NOT NULL,
    activo            BOOLEAN      NOT NULL DEFAULT TRUE,
    intentos_fallidos SMALLINT     NOT NULL DEFAULT 0,
    bloqueado_hasta   TIMESTAMPTZ,
    creado_en         TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE sede (
    id                  SMALLSERIAL PRIMARY KEY,
    codigo              VARCHAR(10)  NOT NULL UNIQUE,
    nombre              VARCHAR(120) NOT NULL,
    direccion           VARCHAR(200),
    anexo               CHAR(4),
    -- El número de las series de comprobantes de la sede (F00n, B00n, FC0n, BC0n): único en toda la empresa.
    numero_serie        SMALLINT     NOT NULL UNIQUE CHECK (numero_serie BETWEEN 1 AND 99),
    -- Por dónde la app del dueño llega a la celda para verla en vivo.
    url_publica         VARCHAR(200),
    -- SHA-256 (hex) de la clave con que la celda se identifica; la clave se muestra una sola vez.
    clave_hash          CHAR(64)     NOT NULL,
    activa              BOOLEAN      NOT NULL DEFAULT TRUE,
    -- Lo que el dueño quiere: la celda lo recoge en su siguiente latido.
    bloqueada           BOOLEAN      NOT NULL DEFAULT FALSE,
    bloqueo_motivo      VARCHAR(200),
    -- Lo último que la celda informó de sí misma.
    ultimo_latido       TIMESTAMPTZ,
    version_api         VARCHAR(60),
    ultima_venta_en     TIMESTAMPTZ,
    pendientes_de_envio INTEGER,
    bloqueada_informada BOOLEAN,
    numero_serie_informado SMALLINT,
    creada_en           TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE orden (
    id            BIGSERIAL PRIMARY KEY,
    sede_id       SMALLINT     NOT NULL REFERENCES sede (id),
    tipo          VARCHAR(12)  NOT NULL CHECK (tipo IN ('BLOQUEAR', 'DESBLOQUEAR')),
    motivo        VARCHAR(200),
    creada_en     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    creada_por    VARCHAR(50)  NOT NULL,
    -- Cuándo se le entregó a la celda por primera vez, y cuándo confirmó haberla ejecutado.
    entregada_en  TIMESTAMPTZ,
    confirmada_en TIMESTAMPTZ,
    resultado     VARCHAR(200)
);
CREATE INDEX orden_pendiente ON orden (sede_id, id) WHERE confirmada_en IS NULL;
