-- Novedades de la sede (docs/v2/backend.md 4.29): lo importante que pasó (una caja que no cuadró, un comprobante
-- rechazado, un bloqueo, un precio nuevo, un ingreso que espera aprobación), con los datos para contarlo en una frase.
-- La API la anota después del commit de la operación, en su propia transacción: anotarla nunca frena la operación.
-- «id» es el número creciente con el que se piden (GET /novedades?despuesDe=). Se conservan 30 días.
CREATE TABLE novedad (
    id     bigserial   PRIMARY KEY,
    tipo   varchar(30) NOT NULL,
    cuando timestamptz NOT NULL,
    -- username (en minúsculas) de quien hizo la acción; NULL si la hizo el sistema
    autor  varchar(60),
    -- un mismo hecho avisado dos veces (un reintento) no se anota dos veces; NULL si el hecho no se repite
    clave  varchar(80) UNIQUE,
    datos  jsonb       NOT NULL
);
CREATE INDEX ix_novedad_cuando ON novedad (cuando);

-- Para el centro: mismo criterio que V24 (los datos de la frase no llevan nada sensible).
CREATE VIEW analitica.novedad AS
    SELECT id, tipo, cuando, autor, clave, datos FROM novedad;
GRANT SELECT ON analitica.novedad TO grifo_analitica;

-- Viaja al centro en los lotes de la bandeja de salida (V31), solo al nacer. El ingreso pendiente no sale: lo aprueba
-- el administrador de la sede.
CREATE TRIGGER al_centro AFTER INSERT ON novedad
    FOR EACH ROW WHEN (NEW.tipo <> 'ingreso_pendiente') EXECUTE FUNCTION anotar_para_el_centro('novedad', 'id');
