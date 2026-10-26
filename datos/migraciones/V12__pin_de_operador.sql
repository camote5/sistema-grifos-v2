-- V12: en una terminal activada, el operador toca su nombre y escribe un PIN de 4 a 6 dígitos en
-- lugar de usuario y contraseña. Solo se guarda el hash BCrypt del PIN. Tras 5 intentos fallidos
-- seguidos, el PIN se bloquea 15 minutos; la contraseña sigue sirviendo.
-- Diseño: docs/v2/backend.md, sección 4.2.
ALTER TABLE usuario
    ADD COLUMN pin_hash            varchar(100),
    ADD COLUMN pin_intentos        smallint    NOT NULL DEFAULT 0,
    ADD COLUMN pin_bloqueado_hasta timestamptz;
