#!/usr/bin/env bash
# Auditoría de cuadre después de una prueba (test-rendimiento/README.md): comprueba, directo en la base de cada sede
# y en el consolidado del centro, que la carga no dejó nada descuadrado. Sale con 1 si algo no cuadra.
#   ./auditoria.sh            → E01 y E02
# Necesita el acceso por SSH a las máquinas de la demo (/proyectos/despliegue/scripts/vm.sh).
set -uo pipefail
source "${DESPLIEGUE:-/proyectos/despliegue}/scripts/vm.sh"
mal=0

sede() {   # $1 código  $2 dirección  $3 contenedor de su base
    local codigo="$1" ip="$2" base="$3"
    q() { en_vm "$ip" "docker exec $base psql -U grifo -d grifo_v2 -AtF' | ' -c \"$1\"" </dev/null; }
    echo "== $codigo"
    # la bandeja de salida debe estar vacía antes de comparar con el centro
    for _ in $(seq 1 60); do [[ "$(q "select count(*) from evento_salida where enviado_en is null")" == 0 ]] && break; sleep 5; done
    local pendientes; pendientes="$(q "select count(*) from evento_salida where enviado_en is null")"
    local apartadas; apartadas="$(q "select count(*) from evento_salida where error is not null")"
    local ventas; ventas="$(q "select count(*), coalesce(sum(total),0) from venta where estado='EMITIDA'")"
    local db; db="$(nodo_db)"
    local centro; centro="$(en_vm "$db" "sudo -u postgres psql -d grifo_central -AtF' | ' -c \"select count(*), coalesce(sum(v.total),0) from consolidado.venta v join sede s on s.id=v.sede_id where s.codigo='$codigo' and v.estado='EMITIDA'\"" </dev/null)"
    revisar() { if [[ "$2" == "$3" ]]; then echo "  ok   $1: $2"; else echo "  MAL  $1: $2  ≠  $3"; mal=1; fi; }
    revisar "ventas emitidas (cantidad | total) sede = centro" "$ventas" "$centro"
    revisar "eventos sin enviar al centro" "$pendientes" "0"
    revisar "filas que el centro rechazó" "$apartadas" "0"
    revisar "ventas con el mismo uuid repetido" "$(q "select count(*) - count(distinct uuid) from venta")" "0"
    revisar "comprobantes con serie y número repetidos" "$(q "select count(*) - count(distinct (serie, numero)) from comprobante")" "0"
    revisar "series con huecos o correlativo distinto del último emitido" "$(q "select count(*) from (select c.serie, count(*) n, max(c.numero) m, min(c.numero) i from comprobante c group by c.serie) x join serie_comprobante s on btrim(s.serie) = btrim(x.serie) where x.n <> x.m - x.i + 1 or x.m <> s.ultimo_numero")" "0"
    revisar "ventas cuyos pagos no suman su total" "$(q "select count(*) from venta v where v.total <> (select coalesce(sum(monto),0) from pago_venta p where p.venta_id = v.id)")" "0"
    revisar "ventas cuyo detalle no suma su total" "$(q "select count(*) from venta v where v.total <> (select coalesce(sum(importe),0) from venta_detalle d where d.venta_id = v.id)")" "0"
    revisar "detalles de combustible sin despacho o con otro importe o volumen" "$(q "select count(*) from venta_detalle d join producto p on p.id = d.producto_id left join despacho x on x.id = d.despacho_id where p.tipo = 'COMBUSTIBLE' and (x.id is null or x.monto <> d.importe or x.galones <> d.cantidad)")" "0"
    revisar "despachos que no pertenecen a ninguna venta" "$(q "select count(*) from despacho x where not exists (select 1 from venta_detalle d where d.despacho_id = x.id)")" "0"
    revisar "ventas cobradas con un precio que no era el vigente en ese instante" "$(q "select count(*) from venta_detalle d join venta v on v.id = d.venta_id join producto p on p.id = d.producto_id join turno_caja c on c.id = v.turno_caja_id where p.tipo = 'COMBUSTIBLE' and not exists (select 1 from precio_producto pp where pp.producto_id = d.producto_id and pp.precio = d.precio_unitario and pp.vigente_desde <= v.fecha_hora and (pp.vigente_hasta is null or pp.vigente_hasta >= v.fecha_hora) and (pp.estacion_id = c.estacion_id or pp.estacion_id is null))")" "0"
    echo "  dato tanques con stock negativo: $(q "select count(*) from tanque t where (select coalesce(sum(r.volumen_gal),0) from recepcion_cisterna r where r.tanque_id = t.id) - (select coalesce(sum(x.galones),0) from despacho x where x.tanque_id = t.id) < 0")"
    echo "  dato despachado por tanque: $(q "select string_agg(t.codigo || ' ' || d.g, ' · ' order by t.codigo) from tanque t join (select tanque_id, sum(galones) g from despacho group by 1) d on d.tanque_id = t.id")"
}

sede E01 10.10.50.11 grifo_demo_db
sede E02 10.10.50.12 grifo_e02_db
[[ "$mal" == 0 ]] && echo "AUDITORÍA: todo cuadra" || echo "AUDITORÍA: hay descuadres"
exit "$mal"
