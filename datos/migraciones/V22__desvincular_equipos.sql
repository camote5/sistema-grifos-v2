-- Control de terminales (docs/v2/backend.md 4.1): cada solicitud canjeada es un equipo que tuvo la
-- terminal. Se guarda cuándo se activó y, si el administrador lo desvinculó, quién y cuándo.

ALTER TABLE solicitud_activacion
    ADD COLUMN usada_en        timestamptz,
    ADD COLUMN desvinculada_en timestamptz,
    ADD COLUMN desvinculada_por int REFERENCES usuario(id),
    ADD CONSTRAINT solicitud_activacion_desvinculada_usada
        CHECK (desvinculada_en IS NULL OR (estado = 'USADA' AND desvinculada_por IS NOT NULL));

-- El equipo vinculado hoy a cada terminal se activó cuando la terminal: la última solicitud canjeada.
UPDATE solicitud_activacion s SET usada_en = t.activada_en
FROM terminal t
WHERE t.id = s.terminal_id AND t.credencial_hash IS NOT NULL
  AND s.id = (SELECT max(u.id) FROM solicitud_activacion u WHERE u.terminal_id = t.id AND u.estado = 'USADA');

CREATE INDEX solicitud_activacion_equipos ON solicitud_activacion (terminal_id, id) WHERE estado = 'USADA';
