#!/usr/bin/env bash
# El estado de la demo de un vistazo: las máquinas virtuales, los contenedores de cada una y lo que el centro sabe de
# cada sede (en línea, versión, cuánto le falta enviar, alertas). Solo lee. Sale con 1 si algo no está bien.
set -uo pipefail
cd "$(dirname "$0")/.."
source scripts/vm.sh

mal=0
echo "== Máquinas virtuales"
while read -r nombre ip tipo prefijo; do
    estado="$(virsh -c qemu:///system domstate "$nombre" 2>/dev/null || echo "no existe")"
    if [[ "$estado" != running ]]; then printf '  MAL %-9s %-12s %s\n' "$nombre" "$ip" "$estado"; mal=1; continue; fi
    if [[ "$tipo" == db ]]; then
        resumen="$(en_vm "$ip" "systemctl is-active patroni etcd | tr '\n' ' ' | awk '{printf \"patroni %s · etcd %s\", \$1, \$2}'; free -m | awk 'NR==2{printf \" · memoria %d de %d MB\", \$3, \$2}'" </dev/null 2>/dev/null)"
        [[ "$resumen" == "patroni active · etcd active"* ]] || resumen="MAL: $resumen"
    else
        resumen="$(en_vm "$ip" "docker ps -a --format '{{.Names}} {{.Status}}' | awk '{t++} /unhealthy|Restarting|Exited|starting/{m++; n=n\" \"\$1} END {printf \"%d contenedores\", t; if (m) printf \", MAL:%s\", n}'; free -m | awk 'NR==2{printf \" · memoria %d de %d MB\", \$3, \$2}'" </dev/null 2>/dev/null)"
    fi
    if [[ -z "$resumen" ]]; then resumen="no responde por SSH"; mal=1; fi
    marca="ok "; [[ "$resumen" == *MAL* ]] && { marca="MAL"; mal=1; }
    printf '  %s %-9s %-12s %s\n' "$marca" "$nombre" "$ip" "$resumen"
done < <(maquinas)

echo "== Base del centro (Patroni)"
if db="$(nodo_db)"; then
    nodos="$(en_vm "$db" 'sudo -u postgres patronictl -c /etc/patroni/config.yml list -f json' </dev/null 2>/dev/null)"
    jq -r '.[] | "  \(if .State == "running" or .State == "streaming" then "ok " else "MAL" end) \(.Member) · \(.Role) · \(.State)"' <<<"$nodos"
    [[ "$(jq '[.[] | select(.State == "running" or .State == "streaming")] | length' <<<"$nodos")" == 3 ]] || mal=1
    [[ "$(jq '[.[] | select(.Role == "Leader")] | length' <<<"$nodos")" == 1 ]] || mal=1
else
    echo "  MAL ningún nodo responde"; mal=1
fi

echo "== Sedes según el centro"
central="$CENTRO/central/api/v1"
clave="$(sed -n 's/^Dueño: [^ ]* \/ //p' estado/credenciales-centro.txt 2>/dev/null)"
usuario="$(sed -n 's/^Dueño: \([^ ]*\) \/ .*/\1/p' estado/credenciales-centro.txt 2>/dev/null)"
token="$(jq -n --arg u "$usuario" --arg p "$clave" '{username:$u,password:$p}' \
    | curl -fsS -m 10 -H 'Content-Type: application/json' -d @- "$central/auth/login" 2>/dev/null | jq -r '.token // empty')"
if [[ -z "$token" ]]; then
    echo "  MAL no se pudo ingresar al centro"; mal=1
else
    sedes="$(curl -fsS -m 10 -H "Authorization: Bearer $token" "$central/sedes")"
    jq -r '.[] | select(.activa | not) | "  --  \(.codigo) \(.nombre) · dada de baja"' <<<"$sedes"
    jq -r '.[] | select(.activa) | "  \(if (.alertas|length) > 0 or (.enLinea|not) then "MAL" else "ok " end) \(.codigo) \(.nombre) · \(if .enLinea then "en línea" else "SIN CONEXIÓN" end) · versión \(.versionApi // "?") · por enviar \(.pendientesDeEnvio // "?") · \(if .bloqueada then "BLOQUEADA · " else "" end)alertas: \(if (.alertas|length) > 0 then (.alertas|join(", ")) else "ninguna" end)"' <<<"$sedes"
    jq -e 'all(.[] | select(.activa); .enLinea and (.alertas|length) == 0)' <<<"$sedes" >/dev/null || mal=1
fi

echo "== Enlaces públicos"
tailscale funnel status 2>/dev/null | grep -E '^https|proxy' | paste - - | awk '{print "  "$1" → "$NF}'
echo "== Versión desplegada: $(jq -r '.commit + " · " + .desplegado' estado/version.json 2>/dev/null)"
free -m | awk 'NR==2{printf "== Este equipo: memoria disponible %d de %d MB\n", $7, $2}'
exit "$mal"
