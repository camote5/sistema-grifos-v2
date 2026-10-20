-- V2: una empresa con varias estaciones, terminales registradas y roles de la v2.
-- Diseño: docs/v2/backend.md, secciones 1 a 4.2.

-- ============================================================
-- Empresa y estaciones
-- ============================================================

-- Una sola empresa (un RUC). Los datos del emisor de los comprobantes salen de aquí.
CREATE TABLE empresa (
    id               smallint     PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    ruc              char(11)     NOT NULL CHECK (ruc ~ '^(10|15|17|20)[0-9]{9}$'),
    razon_social     varchar(150) NOT NULL,
    nombre_comercial varchar(100),
    direccion_fiscal varchar(200) NOT NULL,
    ubigeo           char(6)      CHECK (ubigeo ~ '^[0-9]{6}$')
);

-- Cada estación es un establecimiento ante SUNAT; codigo_sunat es su código de anexo.
CREATE TABLE estacion (
    id           smallserial  PRIMARY KEY,
    codigo       varchar(10)  NOT NULL UNIQUE,
    nombre       varchar(80)  NOT NULL,
    direccion    varchar(200) NOT NULL,
    codigo_sunat char(4)      NOT NULL UNIQUE CHECK (codigo_sunat ~ '^[0-9]{4}$'),
    activo       boolean      NOT NULL DEFAULT true
);

-- Lo registrado antes de la v2 pasa a la estación principal.
INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat)
VALUES ('E01', 'Estación principal', 'Por definir', '0000');

-- Islas y tanques pertenecen a una estación; su código se repite entre estaciones.
ALTER TABLE isla ADD COLUMN estacion_id smallint REFERENCES estacion(id);
UPDATE isla SET estacion_id = (SELECT id FROM estacion WHERE codigo = 'E01');
ALTER TABLE isla ALTER COLUMN estacion_id SET NOT NULL;
ALTER TABLE isla DROP CONSTRAINT isla_codigo_key;
ALTER TABLE isla ADD CONSTRAINT isla_estacion_codigo_key UNIQUE (estacion_id, codigo);

ALTER TABLE tanque ADD COLUMN estacion_id smallint REFERENCES estacion(id);
UPDATE tanque SET estacion_id = (SELECT id FROM estacion WHERE codigo = 'E01');
ALTER TABLE tanque ALTER COLUMN estacion_id SET NOT NULL;
ALTER TABLE tanque DROP CONSTRAINT tanque_codigo_key;
ALTER TABLE tanque ADD CONSTRAINT tanque_estacion_codigo_key UNIQUE (estacion_id, codigo);

-- El código del surtidor es único dentro de su estación; la API lo valida porque la estación
-- se conoce a través de la isla. La base garantiza al menos que no se repita en la isla.
ALTER TABLE surtidor DROP CONSTRAINT surtidor_codigo_key;
ALTER TABLE surtidor ADD CONSTRAINT surtidor_isla_codigo_key UNIQUE (isla_id, codigo);

-- ============================================================
-- Terminales y sesiones
-- ============================================================

-- Equipo registrado de una estación. Con isla es una terminal de playa; sin isla, de oficina.
-- Solo se guardan hashes SHA-256: la credencial y el código de activación no se pueden leer.
CREATE TABLE terminal (
    id                serial       PRIMARY KEY,
    estacion_id       smallint     NOT NULL REFERENCES estacion(id),
    isla_id           smallint     REFERENCES isla(id),
    codigo            varchar(10)  NOT NULL,
    nombre            varchar(50)  NOT NULL,
    credencial_hash   char(64),
    activacion_hash   char(64),
    activacion_vence  timestamptz,
    activada_en       timestamptz,
    activo            boolean      NOT NULL DEFAULT true,
    UNIQUE (estacion_id, codigo),
    CHECK ((activacion_hash IS NULL) = (activacion_vence IS NULL))
);
CREATE UNIQUE INDEX ux_terminal_credencial ON terminal (credencial_hash) WHERE credencial_hash IS NOT NULL;
CREATE UNIQUE INDEX ux_terminal_activacion ON terminal (activacion_hash) WHERE activacion_hash IS NOT NULL;

-- Cada inicio de sesión en una terminal: responde en qué terminal trabajó cada usuario.
-- Un usuario tiene como máximo una sesión abierta; al entrar en otra terminal la anterior se cierra.
CREATE TABLE sesion_terminal (
    id          bigserial    PRIMARY KEY,
    usuario_id  int          NOT NULL REFERENCES usuario(id),
    terminal_id int          NOT NULL REFERENCES terminal(id),
    inicio      timestamptz  NOT NULL DEFAULT now(),
    fin         timestamptz,
    motivo_fin  varchar(13)  CHECK (motivo_fin IN ('SALIDA', 'REEMPLAZADA', 'CERRADA_ADMIN')),
    CHECK ((fin IS NULL) = (motivo_fin IS NULL)),
    CHECK (fin IS NULL OR fin >= inicio)
);
CREATE UNIQUE INDEX ux_sesion_abierta_usuario ON sesion_terminal (usuario_id) WHERE fin IS NULL;
CREATE INDEX ix_sesion_terminal_inicio ON sesion_terminal (terminal_id, inicio);

-- ============================================================
-- Roles de la v2
-- ============================================================

-- OPERADOR reemplaza a CAJERO y PLAYERO: cobra en la terminal de playa.
-- DUENO usa la app móvil (solo lectura). REPORTES es la cuenta de servicio de la IA.
INSERT INTO rol (codigo, nombre) VALUES
    ('OPERADOR', 'Operador de playa'),
    ('DUENO',    'Dueño'),
    ('REPORTES', 'Servicio de reportes');

UPDATE usuario SET rol_id = (SELECT id FROM rol WHERE codigo = 'OPERADOR')
WHERE rol_id IN (SELECT id FROM rol WHERE codigo IN ('CAJERO', 'PLAYERO'));

DELETE FROM rol WHERE codigo IN ('CAJERO', 'PLAYERO');
