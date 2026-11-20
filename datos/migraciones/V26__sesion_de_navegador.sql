-- Sesión del navegador (docs/v2/backend.md 4.2): el token de acceso dura 15 minutos y se renueva con la
-- cookie grifo_renovacion. Cada renovación usa la fila y crea otra de la misma familia (la cadena de un
-- ingreso); si llega una ya usada, alguien la copió y se revoca toda la familia. Solo se guarda el
-- SHA-256 del valor de la cookie. sesion_terminal_id es nulo en el panel.
CREATE TABLE sesion_renovacion (
    id                 bigserial    PRIMARY KEY,
    usuario_id         int          NOT NULL REFERENCES usuario(id),
    sesion_terminal_id bigint       REFERENCES sesion_terminal(id),
    familia            uuid         NOT NULL,
    token_hash         char(64)     NOT NULL UNIQUE,
    creado_en          timestamptz  NOT NULL,
    vence_en           timestamptz  NOT NULL,
    usado_en           timestamptz,
    revocado_en        timestamptz
);
CREATE INDEX sesion_renovacion_familia ON sesion_renovacion (familia);
CREATE INDEX sesion_renovacion_vigentes ON sesion_renovacion (usuario_id) WHERE revocado_en IS NULL;
