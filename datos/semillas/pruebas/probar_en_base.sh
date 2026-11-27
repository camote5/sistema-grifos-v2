#!/usr/bin/env bash
# Prueba el historial simulado contra una base REAL y vacía: la crea, le aplica datos/migraciones en orden (como
# Flyway), carga un equipamiento mínimo, genera y aplica el historial, y audita el cuadre con las mismas consultas de
# test-rendimiento/auditoria.sh. Nunca toca la base de desarrollo ni la de una sede: la base es nueva y se borra al
# final (salvo CONSERVAR=1, para usarla en la prueba de la predicción).
#
#   ADMIN_URL=postgresql://grifo:grifo@localhost:5434/postgres datos/semillas/pruebas/probar_en_base.sh [dias]
set -euo pipefail
cd "$(dirname "$0")/../../.."
ADMIN_URL="${ADMIN_URL:?Define ADMIN_URL: una conexión con permiso para crear bases (no la de desarrollo)}"
BASE="grifo_historial_prueba_$$"
URL="${ADMIN_URL%/*}/$BASE"
DIAS="${1:-180}"
SQL="$(mktemp --suffix=.sql)"
limpiar() { rm -f "$SQL"; [[ "${CONSERVAR:-0}" == 1 ]] || psql -X -q "$ADMIN_URL" -c "DROP DATABASE IF EXISTS $BASE" >/dev/null; }
trap limpiar EXIT

psql -X -q "$ADMIN_URL" -c "CREATE DATABASE $BASE" >/dev/null
for archivo in $(ls datos/migraciones/V*__*.sql | sort -t V -k2 -n); do
    psql -X -q -v ON_ERROR_STOP=1 "$URL" -f "$archivo" >/dev/null
done
echo "migraciones aplicadas: $(ls datos/migraciones/V*__*.sql | wc -l)"

# Una sede con 2 islas, 3 combustibles, 3 tanques, 4 mangueras, 3 operadores, su serie de boletas y precios vigentes.
psql -X -q -v ON_ERROR_STOP=1 "$URL" <<'SQL' >/dev/null
INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat) VALUES ('E09', 'Sede de prueba', 'Av. Prueba 9', '0009');
SELECT asegurar_islas((SELECT id FROM estacion WHERE codigo = 'E09'), 2::smallint);
INSERT INTO usuario (username, password_hash, rol_id) VALUES ('admin.prueba', 'sin-clave', (SELECT id FROM rol WHERE codigo = 'ADMIN'));
INSERT INTO trabajador (dni, nombres, apellidos) VALUES ('40900001', 'Rosa', 'Quispe'), ('40900002', 'Luis', 'Pari'), ('40900003', 'Ana', 'Rojas');
INSERT INTO usuario (username, password_hash, rol_id, trabajador_id)
    SELECT 'op.' || t.dni, 'sin-clave', (SELECT id FROM rol WHERE codigo = 'OPERADOR'), t.id FROM trabajador t WHERE t.dni LIKE '409%';
INSERT INTO serie_comprobante (estacion_id, tipo, serie) SELECT id, '03', 'B009' FROM estacion WHERE codigo = 'E09';
INSERT INTO producto (codigo, nombre, tipo, unidad, letra_ramal, combustible_clave)
    SELECT codigo, nombre, 'COMBUSTIBLE', unidad, letra_ramal, clave FROM combustible
    WHERE clave IN ('GASOHOL_REGULAR', 'DIESEL_B5_S50', 'GLP') AND NOT EXISTS (SELECT 1 FROM producto p WHERE p.combustible_clave = combustible.clave);
INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, nivel_minimo_gal, nivel_critico_gal)
    SELECT e.id, x.codigo, p.id, x.capacidad, x.minimo, x.critico FROM estacion e,
           (VALUES ('T-REG', 'GASOHOL_REGULAR', 6000, 1500, 600), ('T-DIE', 'DIESEL_B5_S50', 8000, 2000, 800),
                   ('T-GLP', 'GLP', 4000, 1000, 400)) AS x(codigo, clave, capacidad, minimo, critico)
           JOIN producto p ON p.combustible_clave = x.clave WHERE e.codigo = 'E09';
INSERT INTO ramal (estacion_id, tanque_id, numero, codigo)
    SELECT t.estacion_id, t.id, n, p.letra_ramal || '-R-' || n FROM tanque t JOIN producto p ON p.id = t.producto_id,
           generate_series(1, 2) n;
-- asegurar_islas ya creó el surtidor S1 de cada isla y sus dos terminales
INSERT INTO manguera (surtidor_id, tanque_id, ramal_id, numero)
    SELECT s.id, r.tanque_id, r.id, row_number() OVER (PARTITION BY s.id ORDER BY r.id)
    FROM surtidor s JOIN isla i ON i.id = s.isla_id AND i.estacion_id = (SELECT id FROM estacion WHERE codigo = 'E09')
    JOIN ramal r ON r.estacion_id = i.estacion_id AND ((i.numero = 1 AND r.codigo IN ('R-R-1', 'D-R-1')) OR (i.numero = 2 AND r.codigo IN ('R-R-2', 'G-R-1')));
UPDATE terminal SET activada_en = now() WHERE estacion_id = (SELECT id FROM estacion WHERE codigo = 'E09');
INSERT INTO precio_producto (producto_id, estacion_id, precio, vigente_desde, registrado_por)
    SELECT p.id, e.id, x.precio, now() - interval '2 days', (SELECT id FROM usuario WHERE username = 'admin.prueba')
    FROM estacion e, (VALUES ('GASOHOL_REGULAR', 17.33), ('DIESEL_B5_S50', 21.81), ('GLP', 7.72)) AS x(clave, precio)
    JOIN producto p ON p.combustible_clave = x.clave WHERE e.codigo = 'E09';
SQL
echo "equipamiento de E09: $(psql -X -At "$URL" -c "select (select count(*) from isla i join estacion e on e.id=i.estacion_id where e.codigo='E09')||' islas, '||(select count(*) from manguera)||' mangueras, '||(select count(*) from tanque)||' tanques, '||(select count(*) from usuario u join rol r on r.id=u.rol_id where r.codigo='OPERADOR')||' operadores'")"

inicio=$SECONDS
python3 datos/semillas/historial_simulado.py --psql "psql $URL" --sede E09 --dias "$DIAS" --salida "$SQL"
psql -X -q -v ON_ERROR_STOP=1 "$URL" -f "$SQL" >/dev/null
echo "historial aplicado en $((SECONDS - inicio)) s"
echo "otra vez sobre la misma sede (debe negarse): $(python3 datos/semillas/historial_simulado.py --psql "psql $URL" --sede E09 --salida /dev/null 2>&1 | tail -1)"

mal=0
q() { psql -X -At -F' | ' "$URL" -c "$1"; }
revisar() { if [[ "$2" == "$3" ]]; then echo "  ok   $1: $2"; else echo "  MAL  $1: $2  ≠  $3"; mal=1; fi; }
echo "== auditoría"
echo "  dato ventas (cantidad | total): $(q "select count(*), sum(total) from venta")"
revisar "ventas con el mismo uuid repetido" "$(q "select count(*) - count(distinct uuid) from venta")" "0"
revisar "comprobantes con serie y número repetidos" "$(q "select count(*) - count(distinct (serie, numero)) from comprobante")" "0"
revisar "series con huecos o correlativo distinto del último emitido" "$(q "select count(*) from (select c.serie, count(*) n, max(c.numero) m, min(c.numero) i from comprobante c group by c.serie) x join serie_comprobante s on s.serie = x.serie where x.n <> x.m - x.i + 1 or s.ultimo_numero <> x.m or x.i <> 1")" "0"
revisar "ventas cuyos pagos no suman su total" "$(q "select count(*) from venta v where v.total <> (select coalesce(sum(monto),0) from pago_venta p where p.venta_id = v.id)")" "0"
revisar "ventas cuyo detalle no suma su total" "$(q "select count(*) from venta v where v.total <> (select coalesce(sum(importe),0) from venta_detalle d where d.venta_id = v.id)")" "0"
revisar "ventas cuya base gravada más IGV no da el total" "$(q "select count(*) from venta where subtotal + igv <> total or subtotal <> round(total / 1.18, 2)")" "0"
revisar "detalles sin despacho o con otro importe o volumen" "$(q "select count(*) from venta_detalle d left join despacho x on x.id = d.despacho_id where x.id is null or x.monto <> d.importe or x.galones <> d.cantidad or round(x.galones * x.precio_unitario, 2) <> x.monto")" "0"
revisar "ventas cobradas con un precio que no era el vigente en ese instante" "$(q "select count(*) from venta_detalle d join venta v on v.id = d.venta_id join turno_caja c on c.id = v.turno_caja_id where d.precio_unitario <> (select pp.precio from precio_producto pp where pp.producto_id = d.producto_id and pp.vigente_desde <= v.fecha_hora and (pp.vigente_hasta is null or pp.vigente_hasta > v.fecha_hora) and (pp.estacion_id = c.estacion_id or pp.estacion_id is null) order by pp.estacion_id nulls last limit 1)")" "0"
revisar "ventas fuera del horario de su caja" "$(q "select count(*) from venta v join turno_caja c on c.id = v.turno_caja_id where v.fecha_hora < c.abierto_en or v.fecha_hora >= c.cerrado_en")" "0"
revisar "cajas cuyo efectivo esperado no es el inicial más el efectivo vendido" "$(q "select count(*) from turno_caja c where c.efectivo_esperado <> c.monto_inicial + (select coalesce(sum(p.monto),0) from pago_venta p join venta v on v.id = p.venta_id where v.turno_caja_id = c.id and p.medio_pago = 'EFECTIVO')")" "0"
revisar "tanques con stock teórico negativo o sobre su capacidad" "$(q "select count(*) from tanque t where (select coalesce(sum(volumen_gal),0) from recepcion_cisterna where tanque_id = t.id) - (select coalesce(sum(galones),0) from despacho where tanque_id = t.id) not between 0 and t.capacidad_gal")" "0"
revisar "mediciones sobre la capacidad" "$(q "select count(*) from medicion_tanque m join tanque t on t.id = m.tanque_id where m.volumen_gal > t.capacidad_gal")" "0"
revisar "jornadas cuyos minutos trabajados no son su salida menos su entrada" "$(q "select count(*) from asistencia where minutos_trabajados <> floor(extract(epoch from hora_salida - hora_entrada) / 60)")" "0"
revisar "cajas sin la jornada de su operador ese turno" "$(q "select count(*) from turno_caja c join usuario u on u.id = c.operador_id where not exists (select 1 from asistencia a where a.trabajador_id = u.trabajador_id and a.fecha = c.fecha and a.turno_id = c.turno_id)")" "0"
echo "  dato jornadas | programadas | faltas | tardanzas: $(q "select (select count(*) from asistencia), (select count(*) from programacion_turno), (select count(*) from programacion_turno p where not exists (select 1 from asistencia a where a.trabajador_id = p.trabajador_id and a.fecha = p.fecha and a.turno_id = p.turno_id)), (select count(*) from asistencia where minutos_tardanza > 0)")"
revisar "cajas sin la marca de historial simulado" "$(q "select count(*) from turno_caja where observacion is distinct from 'Historial simulado'")" "0"
echo "  dato eventos para el centro en la bandeja: $(q "select count(*) from evento_salida")"
echo "  dato despachado por tanque: $(q "select string_agg(t.codigo || ' ' || d.g, ' · ' order by t.codigo) from tanque t join (select tanque_id, sum(galones) g from despacho group by 1) d on d.tanque_id = t.id")"
[[ "${CONSERVAR:-0}" == 1 ]] && echo "base conservada: $URL"
[[ "$mal" == 0 ]] && echo "AUDITORÍA: todo cuadra" || echo "AUDITORÍA: hay descuadres"
exit "$mal"
