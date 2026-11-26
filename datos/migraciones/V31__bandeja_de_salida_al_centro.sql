-- Bandeja de salida hacia el centro (docs/v2/backend.md 4.21). Cada cambio que le interesa al dueño se anota aquí
-- EN LA MISMA TRANSACCIÓN que el cambio, con un disparador: no depende de que el código se acuerde de avisar. La API
-- envía después las filas al centro por lotes; vender nunca espera a ese envío.
--
-- Solo se anota QUÉ fila cambió (tabla e id). Al enviar, la API lee el estado actual de esa fila de las vistas del
-- esquema «analitica»: lo que sale de la sede es exactamente lo que la analítica ya podía leer (nada sensible).

-- Una sola fila. «activa» la enciende la API cuando tiene un centro configurado; apagada, los disparadores no hacen
-- nada (una instalación sin centro no acumula eventos que nadie enviaría).
CREATE TABLE sincronizacion_central (
    id               smallint    PRIMARY KEY CHECK (id = 1),
    activa           boolean     NOT NULL DEFAULT false,
    -- Cuándo se anotó todo lo que ya existía. NULL: todavía no (se hace al activar).
    carga_inicial_en timestamptz,
    lote             bigint      NOT NULL DEFAULT 0,
    ultimo_envio_en  timestamptz
);
INSERT INTO sincronizacion_central (id) VALUES (1);

CREATE TABLE evento_salida (
    id         bigserial   PRIMARY KEY,
    tabla      varchar(30) NOT NULL,
    fila_id    bigint      NOT NULL,
    borrada    boolean     NOT NULL DEFAULT false,
    creado_en  timestamptz NOT NULL DEFAULT now(),
    enviado_en timestamptz
);
CREATE INDEX ix_evento_salida_pendiente ON evento_salida (id) WHERE enviado_en IS NULL;
CREATE INDEX ix_evento_salida_enviado ON evento_salida (enviado_en) WHERE enviado_en IS NOT NULL;

-- Disparador genérico. Argumentos: la tabla que se anota y la columna de donde sale su id. Con la columna «id» la
-- fila anotada es la propia (y un DELETE la marca borrada); con otra (p. ej. venta_id) se anota al padre, que se
-- vuelve a enviar entero.
CREATE FUNCTION anotar_para_el_centro() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    v_id bigint;
BEGIN
    IF NOT (SELECT activa FROM sincronizacion_central WHERE id = 1) THEN
        RETURN NULL;
    END IF;
    IF TG_OP = 'DELETE' THEN
        EXECUTE format('SELECT ($1).%I::bigint', TG_ARGV[1]) INTO v_id USING OLD;
    ELSE
        EXECUTE format('SELECT ($1).%I::bigint', TG_ARGV[1]) INTO v_id USING NEW;
    END IF;
    IF v_id IS NOT NULL THEN
        INSERT INTO evento_salida (tabla, fila_id, borrada)
        VALUES (TG_ARGV[0], v_id, TG_OP = 'DELETE' AND TG_ARGV[1] = 'id');
    END IF;
    RETURN NULL;
END;
$$;

-- El nombre del operador sale de su trabajador: si cambia, se anota a los usuarios de ese trabajador.
CREATE FUNCTION anotar_operador_del_trabajador() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (SELECT activa FROM sincronizacion_central WHERE id = 1) THEN
        INSERT INTO evento_salida (tabla, fila_id) SELECT 'operador', u.id FROM usuario u WHERE u.trabajador_id = NEW.id;
    END IF;
    RETURN NULL;
END;
$$;

-- Solo las columnas que se envían: un usuario cambia en cada ingreso (intentos, último acceso) y eso no sale.
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE OF codigo, nombre, activo ON estacion
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('estacion', 'id');
CREATE TRIGGER al_centro_usuario AFTER INSERT OR DELETE OR UPDATE OF username, rol_id, activo ON usuario
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('usuario', 'id');
CREATE TRIGGER al_centro_operador AFTER INSERT OR DELETE OR UPDATE OF username, trabajador_id ON usuario
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('operador', 'id');
CREATE TRIGGER al_centro AFTER UPDATE OF nombres, apellidos ON trabajador
    FOR EACH ROW EXECUTE FUNCTION anotar_operador_del_trabajador();
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE OF codigo ON terminal
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('terminal', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE OF nombre ON turno
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('turno', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE ON turno_caja
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('turno_caja', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE ON venta
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('venta', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE ON venta_detalle
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('venta', 'venta_id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE ON pago_venta
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('venta', 'venta_id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE OF codigo, nombre, unidad, combustible_clave ON producto
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('producto', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE OF surtidor_id, numero ON manguera
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('manguera', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE OF isla_id, codigo ON surtidor
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('surtidor', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE OF estacion_id, codigo ON isla
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('isla', 'id');
-- La serie cambia en cada comprobante (su correlativo), pero lo que se envía de ella no: solo alta y baja.
CREATE TRIGGER al_centro AFTER INSERT OR DELETE ON serie_comprobante
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('serie_comprobante', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE OR UPDATE OF estado, mensaje_respuesta, total, venta_id ON comprobante
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('comprobante', 'id');
CREATE TRIGGER al_centro AFTER INSERT OR DELETE
    OR UPDATE OF codigo, producto_id, capacidad_gal, nivel_minimo_gal, nivel_critico_gal, activo, estacion_id ON tanque
    FOR EACH ROW EXECUTE FUNCTION anotar_para_el_centro('tanque', 'id');

-- Los tanques, para el centro (su stock lo calcula la API al enviar). Mismo criterio que V24: sin nada sensible.
CREATE VIEW analitica.tanque AS
    SELECT id, estacion_id, codigo, producto_id, capacidad_gal, nivel_minimo_gal, nivel_critico_gal, activo FROM tanque;
GRANT SELECT ON analitica.tanque TO grifo_analitica;

-- Las órdenes del centro que esta sede ya ejecutó. Si la confirmación se pierde, el centro vuelve a entregar la
-- orden: con esta tabla no se ejecuta dos veces, tampoco después de reiniciar la API (un bloqueo que el
-- administrador ya levantó no se vuelve a aplicar solo).
CREATE TABLE orden_del_centro (
    id            bigint       PRIMARY KEY,
    tipo          varchar(30)  NOT NULL,
    resultado     varchar(200) NOT NULL,
    ejecutada_en  timestamptz  NOT NULL DEFAULT now(),
    confirmada_en timestamptz
);

-- Una fila que el centro rechaza (400) se aparta con su motivo para que no detenga a las demás: queda marcada como
-- enviada y con «error». Se revisa a mano; al volver a cambiar la fila se anota y se intenta de nuevo.
ALTER TABLE evento_salida ADD COLUMN error varchar(300);
