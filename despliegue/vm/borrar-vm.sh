#!/usr/bin/env bash
# Apaga y BORRA una máquina virtual del laboratorio con sus discos. No se puede deshacer.
set -euo pipefail
V="virsh -c qemu:///system"
nombre="${1:?nombre}"
$V destroy "$nombre" >/dev/null 2>&1 || true
$V undefine "$nombre" --nvram >/dev/null 2>&1 || $V undefine "$nombre" >/dev/null 2>&1 || true
for volumen in "$nombre.qcow2" "$nombre-semilla.iso"; do $V vol-delete --pool grifo "$volumen" >/dev/null 2>&1 || true; done
echo "$nombre borrada"
