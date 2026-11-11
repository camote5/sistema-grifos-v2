-- Límite de intentos del ingreso con contraseña (docs/v2/backend.md 4.2). Se cuenta por nombre de usuario
-- tal como se escribió (sin mayúsculas ni espacios), exista o no la cuenta: así la respuesta no revela
-- qué usuarios hay. Vive en la base para que valga igual con varias instancias de la API.

CREATE TABLE intento_login (
    username        varchar(40)  PRIMARY KEY,
    intentos        smallint     NOT NULL DEFAULT 0 CHECK (intentos >= 0),
    bloqueado_hasta timestamptz,
    actualizado_en  timestamptz  NOT NULL
);
CREATE INDEX intento_login_actualizado ON intento_login (actualizado_en);
