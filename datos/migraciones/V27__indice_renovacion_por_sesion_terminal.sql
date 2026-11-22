-- Las cookies de renovación de una sesión de terminal: abrir una familia pregunta si ya hubo alguna para
-- esa sesión, y al cerrarla se revocan todas.
CREATE INDEX sesion_renovacion_sesion_terminal ON sesion_renovacion (sesion_terminal_id)
    WHERE sesion_terminal_id IS NOT NULL;
