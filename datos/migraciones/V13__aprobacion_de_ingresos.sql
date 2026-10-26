-- V13: cada ingreso de un operador a una terminal espera la aprobación del administrador
-- (docs/v2/backend.md, 4.2). Mientras está PENDIENTE el operador ve una pantalla de espera y su
-- token no sirve para trabajar; al APROBARLA entra solo; al RECHAZARLA la sesión se cierra con
-- el motivo. Las sesiones anteriores a esta migración quedan APROBADA.
ALTER TABLE sesion_terminal
    ADD COLUMN estado         varchar(9)   NOT NULL DEFAULT 'APROBADA'
                              CHECK (estado IN ('PENDIENTE', 'APROBADA', 'RECHAZADA')),
    ADD COLUMN resuelta_por   int          REFERENCES usuario(id),
    ADD COLUMN resuelta_en    timestamptz,
    ADD COLUMN motivo_rechazo varchar(200);
ALTER TABLE sesion_terminal ALTER COLUMN estado SET DEFAULT 'PENDIENTE';

-- Un rechazo cierra la sesión con su propio motivo.
ALTER TABLE sesion_terminal DROP CONSTRAINT sesion_terminal_motivo_fin_check;
ALTER TABLE sesion_terminal ADD CONSTRAINT sesion_terminal_motivo_fin_check
    CHECK (motivo_fin IN ('SALIDA', 'REEMPLAZADA', 'CERRADA_ADMIN', 'RECHAZADA'));

-- Las solicitudes que el administrador tiene por resolver.
CREATE INDEX sesion_terminal_pendientes ON sesion_terminal (inicio) WHERE estado = 'PENDIENTE' AND fin IS NULL;
