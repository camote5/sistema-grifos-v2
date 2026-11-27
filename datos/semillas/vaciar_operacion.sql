-- Vacía la OPERACIÓN de la base de una celda para cargarle el historial simulado (historial_simulado.py). Borra ventas,
-- comprobantes, despachos, cajas, crédito, recepciones, mediciones, la bandeja para el centro, y la programación y las
-- jornadas anteriores a hoy. Conserva todo lo demás: estación, equipamiento, personal, clientes, precios y usuarios.
-- Nunca se usa en una sede real: es para preparar una sede de demostración. Sacar antes un respaldo.
-- TRUNCATE sin CASCADE a propósito: si otra tabla dependiera de estas, falla en vez de borrarla sin avisar.
-- Del lado del centro hay que borrar aparte las filas de operación de esa sede (consolidado.*).
BEGIN;
DO $$ BEGIN
    IF (SELECT count(*) FROM estacion) <> 1 THEN
        RAISE EXCEPTION 'Solo para la base de una celda (una sola estación)';
    END IF;
END $$;
UPDATE sesion_terminal SET asistencia_id = NULL
WHERE asistencia_id IN (SELECT id FROM asistencia WHERE fecha < (now() AT TIME ZONE 'America/Lima')::date);
DELETE FROM asistencia WHERE fecha < (now() AT TIME ZONE 'America/Lima')::date;
DELETE FROM programacion_turno WHERE fecha < (now() AT TIME ZONE 'America/Lima')::date;
TRUNCATE venta_detalle, pago_venta, comprobante_archivo, documento_adjunto, comprobante, movimiento_credito,
         devolucion_credito, pago_cliente, venta, despacho, movimiento_caja, turno_caja, recepcion_cisterna,
         medicion_tanque, alerta_tanque, evento_salida;
UPDATE cliente SET saldo_pendiente = 0;
UPDATE serie_comprobante SET ultimo_numero = 0;
COMMIT;
