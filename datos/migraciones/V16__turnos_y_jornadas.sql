-- V16: turnos programados y jornadas del personal (docs/v2/backend.md, 4.14). El administrador
-- programa el turno de cada trabajador día por día; cada turno trabajado deja una jornada en
-- asistencia (tabla de V1 que no se usaba) con sus minutos exactos. Una cuenta no puede tener dos
-- sesiones vigentes: el segundo ingreso se rechaza y queda registrado como anomalía.

-- Programación: un turno por trabajador y fecha; un día sin programación es descanso.
CREATE TABLE programacion_turno (
    id             serial PRIMARY KEY,
    trabajador_id  int          NOT NULL REFERENCES trabajador(id),
    fecha          date         NOT NULL,
    turno_id       smallint     NOT NULL REFERENCES turno(id),
    registrado_por int          NOT NULL REFERENCES usuario(id),
    creado_en      timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (trabajador_id, fecha)
);
CREATE INDEX ix_programacion_turno_fecha ON programacion_turno (fecha);

-- La jornada: turno programado (si había), estado, cómo se cerró y sus minutos.
ALTER TABLE asistencia
    ADD COLUMN programada         boolean      NOT NULL DEFAULT false,
    ADD COLUMN programado_inicio  timestamptz,
    ADD COLUMN programado_fin     timestamptz,
    ADD COLUMN estado             varchar(7)   NOT NULL DEFAULT 'ABIERTA' CHECK (estado IN ('ABIERTA', 'CERRADA')),
    ADD COLUMN cierre             varchar(13)  CHECK (cierre IN ('TRABAJADOR', 'ADMINISTRADOR', 'SIN_CIERRE')),
    ADD COLUMN minutos_trabajados int          NOT NULL DEFAULT 0,
    ADD COLUMN minutos_extra      int          NOT NULL DEFAULT 0,
    ADD COLUMN minutos_falta      int          NOT NULL DEFAULT 0,
    ADD COLUMN minutos_tardanza   int          NOT NULL DEFAULT 0,
    ADD COLUMN cerrada_por        int          REFERENCES usuario(id),
    ADD COLUMN motivo_correccion  varchar(200),
    ADD CONSTRAINT asistencia_programada_coherente CHECK (programada = (programado_inicio IS NOT NULL)),
    ADD CONSTRAINT asistencia_cierre_coherente CHECK ((estado = 'CERRADA') = (cierre IS NOT NULL));

-- Tras «Cerrar turno» se puede abrir otra jornada el mismo día y turno: la regla es una sola
-- jornada abierta por trabajador.
ALTER TABLE asistencia DROP CONSTRAINT asistencia_trabajador_id_fecha_turno_id_key;
CREATE UNIQUE INDEX ux_asistencia_abierta_trabajador ON asistencia (trabajador_id) WHERE estado = 'ABIERTA';
CREATE INDEX ix_asistencia_fecha ON asistencia (fecha);

-- Cada sesión pertenece a una jornada; una sesión cuyo token venció se cierra como VENCIDA.
ALTER TABLE sesion_terminal ADD COLUMN asistencia_id int REFERENCES asistencia(id);
-- Hasta cuándo vale su token: inicio + duración, o la hora de /auth/renovar + duración al aprobarse.
-- Nulo en las sesiones anteriores a V16 (se toma inicio + duración).
ALTER TABLE sesion_terminal ADD COLUMN vence_en timestamptz;
CREATE INDEX ix_sesion_terminal_asistencia ON sesion_terminal (asistencia_id);
ALTER TABLE sesion_terminal DROP CONSTRAINT sesion_terminal_motivo_fin_check;
ALTER TABLE sesion_terminal ADD CONSTRAINT sesion_terminal_motivo_fin_check
    CHECK (motivo_fin IN ('SALIDA', 'REEMPLAZADA', 'CERRADA_ADMIN', 'RECHAZADA', 'VENCIDA'));

-- Cambiar la programación de un día pasado (una falta justificada) queda en el historial de cambios.
ALTER TABLE historial_configuracion DROP CONSTRAINT historial_configuracion_entidad_check;
ALTER TABLE historial_configuracion ADD CONSTRAINT historial_configuracion_entidad_check
    CHECK (entidad IN ('ISLA', 'SURTIDOR', 'MANGUERA', 'TANQUE', 'PRODUCTO', 'PROGRAMA'));

-- Ingresos rechazados porque la cuenta ya tenía una sesión vigente (anomalía).
CREATE TABLE ingreso_rechazado (
    id          serial PRIMARY KEY,
    usuario_id  int          NOT NULL REFERENCES usuario(id),
    terminal_id int          REFERENCES terminal(id),
    fecha_hora  timestamptz  NOT NULL DEFAULT now(),
    motivo      varchar(200) NOT NULL
);
CREATE INDEX ix_ingreso_rechazado_fecha ON ingreso_rechazado (fecha_hora);
