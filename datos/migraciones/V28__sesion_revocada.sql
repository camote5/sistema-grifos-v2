-- Una cookie de renovación reusada (copiada, o dos renovaciones cruzadas) revoca su familia y cierra la
-- sesión de terminal ligada con su propio motivo: el operador vuelve a ingresar con su PIN sin que el
-- administrador la libere, y el token de acceso que quedó en otras manos ya no vende (docs/v2/backend.md 4.2).
ALTER TABLE sesion_terminal DROP CONSTRAINT sesion_terminal_motivo_fin_check;
ALTER TABLE sesion_terminal ADD CONSTRAINT sesion_terminal_motivo_fin_check
    CHECK (motivo_fin IN ('SALIDA', 'REEMPLAZADA', 'CERRADA_ADMIN', 'RECHAZADA', 'VENCIDA', 'REVOCADA'));
