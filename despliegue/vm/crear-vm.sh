#!/usr/bin/env bash
# Crea una máquina virtual del laboratorio: Ubuntu Server 24.04 (imagen cloud) preparada con cloud-init.
#   ./crear-vm.sh <nombre> <mac> <memoria-MB> <vcpu> <disco-GB>
# La dirección IP sale de la MAC (red-grifo.xml). Usuario «grifo», solo con la llave ~/.ssh/grifo_vm (sin contraseña).
# Trae Docker instalado. Si la máquina ya existe, no hace nada. Para borrarla: ./borrar-vm.sh <nombre>
set -euo pipefail
cd "$(dirname "$0")"
V="virsh -c qemu:///system"
nombre="${1:?nombre}"; mac="${2:?mac}"; memoria="${3:?memoria en MB}"; vcpu="${4:?vcpu}"; disco="${5:?disco en GB}"

if $V dominfo "$nombre" >/dev/null 2>&1; then echo "$nombre ya existe"; exit 0; fi

semilla="$(mktemp -d)"; trap 'rm -rf "$semilla"' EXIT
cat > "$semilla/user-data" <<DATOS
#cloud-config
hostname: $nombre
fqdn: $nombre.grifo.lab
timezone: America/Lima
users:
  - name: grifo
    groups: [sudo, docker]
    shell: /bin/bash
    sudo: "ALL=(ALL) NOPASSWD:ALL"
    lock_passwd: true
    ssh_authorized_keys:
      - $(cat ~/.ssh/grifo_vm.pub)
ssh_pwauth: false
package_update: true
packages: [docker.io, docker-compose-v2, qemu-guest-agent, postgresql-client, jq, curl]
runcmd:
  - systemctl enable --now qemu-guest-agent docker
  - touch /var/lib/cloud/grifo-lista
DATOS
printf 'instance-id: %s\nlocal-hostname: %s\n' "$nombre" "$nombre" > "$semilla/meta-data"
cloud-localds "$semilla/semilla.iso" "$semilla/user-data" "$semilla/meta-data"

$V vol-create-as grifo "$nombre.qcow2" "${disco}G" --format qcow2 --backing-vol noble-base.img --backing-vol-format qcow2 >/dev/null
$V vol-create-as grifo "$nombre-semilla.iso" "$(stat -c %s "$semilla/semilla.iso")" --format raw >/dev/null
$V vol-upload --pool grifo "$nombre-semilla.iso" "$semilla/semilla.iso" >/dev/null

virt-install --connect qemu:///system --name "$nombre" --memory "$memoria" --vcpus "$vcpu" --cpu host-passthrough \
    --import --disk "vol=grifo/$nombre.qcow2,bus=virtio" --disk "vol=grifo/$nombre-semilla.iso,device=cdrom" \
    --network "network=grifo,mac=$mac,model=virtio" --osinfo ubuntu24.04 --graphics vnc --noautoconsole --autostart >/dev/null
echo "$nombre creada ($memoria MB, $vcpu vCPU, $disco GB)"
