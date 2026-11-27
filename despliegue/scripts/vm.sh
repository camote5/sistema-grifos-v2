# Funciones comunes para hablar con las máquinas virtuales. Se incluye con «source», no se ejecuta.
VM_SSH=(ssh -i "$HOME/.ssh/grifo_vm" -o BatchMode=yes -o ConnectTimeout=6 -o UserKnownHostsFile="$HOME/.ssh/known_hosts_grifo_vm")
CENTRO="http://10.10.50.40:8090"   # la entrada del centro (máquina «borde»)
maquinas() { grep -vE '^\s*(#|$)' "$(dirname "${BASH_SOURCE[0]}")/../vm/maquinas.txt"; }   # nombre ip tipo prefijo
en_vm() { local ip="$1"; shift; "${VM_SSH[@]}" "grifo@$ip" "$@"; }
# Los archivos de compose de una máquina, según su tipo.
compose_de() { [[ "$1" == celda ]] && echo "-p grifo -f compose.yml -f compose.vm.yml" || echo ""; }
imagenes_de() {
    case "$1" in
        app)   echo "grifo-demo-precios grifo-demo-central grifo-demo-analitica" ;;
        borde) echo "grifo-demo-ia" ;;
        celda) echo "grifo-demo-api grifo-demo-analitica grifo-demo-ia grifo-demo-nginx" ;;
    esac
}
# La dirección de un nodo de la base del centro que responda (cualquiera sirve para leer y para respaldar).
nodo_db() {
    while read -r _ ip tipo _; do
        [[ "$tipo" == db ]] && en_vm "$ip" 'pg_isready -q -h 127.0.0.1' </dev/null 2>/dev/null && { echo "$ip"; return 0; }
    done < <(maquinas)
    return 1
}
