# Claves cifradas en el repositorio — Implementation Plan

**Fecha:** 27/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** que el autodespliegue descifre las claves `despliegue/secretos/**.age` y las deje en cada máquina.

**Arquitectura:** dos funciones nuevas en `despliegue/scripts/vm.sh` (`archivos_de_secretos`, `armar_secretos`) que `enviar_config` llama antes de tocar la máquina; `entorno_de_maquina` suma `secretos.env`. El script de despliegue no cambia.

**Stack:** bash (compatible con macOS: sin `mapfile`, sin `declare -A`), `age` 1.2.

**Spec:** `docs/superpowers/specs/2026-11-27-claves-cifradas-en-el-repositorio-design.md`

## Global Constraints (Restricciones globales)

- Un valor nunca se imprime: ni en errores, ni en el registro, ni en las pruebas.
- El `.env` de la máquina no se lee ni se toca, y gana sobre `secretos.env`.
- Sin archivos `.age` no se exige `age` ni la llave.
- Nombres de variable: `^[A-Z][A-Z0-9_]*$`. Valor: una línea, no vacío, sin comilla simple.
- `secretos.env` queda con permiso 600 en la máquina.

## Review Focus (Foco de revisión)

- Llave privada equivocada o ausente con archivos `.age` presentes → error que nombra el archivo; la máquina no cambia.
- Un valor con `$`, `#` o espacios llega intacto (comillas simples).
- La misma variable en `todas/` y en la máquina → una sola línea, la de la máquina.
- Un `.age` con nombre en minúsculas o con espacios → error.
- `secretos.env` y su copia en `.config-anterior` no quedan legibles por otros usuarios; `.config-nueva` se borra.

---

### Task 1 (Tarea 1): descifrar y entregar las claves

**Files:**
- Modify: `despliegue/scripts/vm.sh`, `despliegue/scripts/pruebas/probar_config.sh`, `.github/workflows/despliegue.yml`
- Create: `despliegue/secretos/llave-publica.txt`

**Interfaces:**
- Produces: `archivos_de_secretos <nombre> <origen>` → una ruta por línea, una por variable (la de la máquina gana);
  `armar_secretos <nombre> <origen> <salida>` → escribe `VARIABLE='valor'` por línea, 0 si bien, 1 nombrando el archivo;
  `entorno_de_maquina` → `--env-file maquina.env --env-file secretos.env --env-file .env`.

- [ ] **Step 1 (Paso 1): Escribir las pruebas que fallan** — sección 7 de `probar_config.sh`, con un par de llaves de `age-keygen` en la carpeta temporal y `GRIFO_LLAVE_SECRETOS` apuntando a la privada: clave de `todas/` llega; la de la máquina gana; valor con `$ # espacio` intacto; permiso 600; sin `.age` queda vacío aun sin llave; llave equivocada, nombre inválido y valor de dos líneas devuelven error, nombran el archivo, no muestran el valor y no tocan la máquina; `.config-nueva` no queda; cada `.age` del repositorio tiene nombre válido.
- [ ] **Step 2 (Paso 2): Verlas fallar** — `bash despliegue/scripts/pruebas/probar_config.sh` → «MAL» en la sección 7.
- [ ] **Step 3 (Paso 3): Implementar** las tres funciones y la llamada en `enviar_config`.
- [ ] **Step 4 (Paso 4): Verlas pasar** — «Todo bien.»
- [ ] **Step 5 (Paso 5):** el CI instala `age`; generar el par de llaves en el equipo de la demo y guardar la pública.
- [ ] **Step 6 (Paso 6): Commit**

### Task 2 (Tarea 2): guía

**Files:** Modify `despliegue/README.md` (sección 8: tabla «Qué viaja», subsección «Claves cifradas» con los comandos para cifrar, cambiar y quitar una clave, y los límites).

- [ ] **Step 1 (Paso 1):** escribir la subsección y corregir la fila «Claves y contraseñas» de la tabla.
- [ ] **Step 2 (Paso 2): Commit**
