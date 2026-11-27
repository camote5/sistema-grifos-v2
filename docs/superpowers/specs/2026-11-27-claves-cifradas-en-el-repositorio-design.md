# Claves cifradas en el repositorio

**Fecha:** 27/11/26

## Intención

Que una clave (hoy, la del modelo en la nube del asistente) se active o se cambie con un PR desde cualquier equipo,
igual que el resto de la configuración (README de `despliegue/`, sección 8), sin que la clave esté nunca en claro en
git. Hasta ahora las claves se escriben a mano en el `/srv/grifo/.env` de cada máquina.

## Metas, no metas y lo que sería un fracaso

- **Metas:** cifrar una clave nueva con solo la llave pública; que el autodespliegue la descifre y la deje en cada
  máquina; que un archivo que no se puede descifrar detenga esa versión; que borrar el archivo quite la clave.
- **No metas:** migrar las claves que ya están en el `.env` de las máquinas (contraseñas de base, llaves de tokens);
  rotación automática; un gestor de secretos externo (lo correcto en producción en la nube).
- **Fracaso:** que un valor aparezca en el registro, en la salida de las pruebas o en claro en el repositorio; que una
  clave del repositorio pise un secreto que la máquina ya tiene.

## Enfoques

| Enfoque | A favor | En contra |
|---|---|---|
| **A. `age`, un archivo por clave** (elegido) | Se cifra con la llave pública: la privada no sale del equipo de la demo. Una sola herramienta. El nombre del archivo es la variable. | Un archivo por valor. |
| B. `sops` + `age`, un archivo por máquina | Nombres visibles en un solo archivo. | Cambiar una clave exige descifrar: la llave privada tendría que estar en cada equipo que edita. Dos herramientas. |
| C. `sops`, un archivo para todo | Lo mínimo en archivos. | Lo de B, y todas las máquinas reciben todas las claves. |

Se eligió A (decisión del usuario, 27/11/26): es la única en que la llave privada vive en un solo equipo y aun así
se puede cambiar una clave desde otro.

## Cómo funciona

- **Dónde van:** `despliegue/secretos/todas/<VARIABLE>.age` (todas las máquinas con servicios) y
  `despliegue/secretos/<nombre>/<VARIABLE>.age` (una máquina; el nombre de `vm/maquinas.txt`). Si la variable está en
  los dos, gana la de la máquina. El contenido es el valor, cifrado con `age -r <llave pública>`.
- **Llaves:** la pública está en `despliegue/secretos/llave-publica.txt`. La privada, solo en el equipo de la demo:
  `llave-secretos.txt` en `/proyectos/despliegue` (permiso 600), o la ruta de `GRIFO_LLAVE_SECRETOS`.
- **Al desplegar** (solo con `GRIFO_CONFIG_DESDE_REPO=si`): `enviar_config` descifra las claves de la máquina y le
  deja `secretos.env` (permiso 600) junto a `maquina.env`. `docker compose` recibe
  `--env-file maquina.env --env-file secretos.env --env-file .env`: el `.env` de la máquina sigue ganando.
- **Sin archivos `.age`** para una máquina, `secretos.env` queda vacío y no hacen falta `age` ni la llave.
- **Errores que detienen el envío**, sin tocar la máquina y nombrando el archivo, nunca el valor: no se puede
  descifrar (llave equivocada o ausente, falta `age`); el nombre no es una variable (`^[A-Z][A-Z0-9_]*$`); el valor
  está vacío, tiene más de una línea o lleva una comilla simple.
- Tras la revisión (27/11/26): también se rechaza un valor con retorno de carro o con espacios en los bordes; todas
  las claves se descifran antes de construir (`comprobar_secretos`); si la máquina ya trae la variable en su `.env`,
  el registro lo avisa con el nombre; el CI rechaza un `.age` sin cifrar o en una carpeta que no es una máquina.
- Los valores se escriben entre comillas simples para que `docker compose` no interprete `$` ni `#`.

## Decisiones de quien lo construye

- `todas/` llega a celda, app y borde; el `compose` de cada una solo usa las variables que nombra.
- `age` se busca en el `PATH` y, si no, en `~/.local/bin` (el cron trae un `PATH` corto).
- Las pruebas usan `age` de verdad con un par de llaves temporal; el CI lo instala.

## Límites

- Si se pierde la llave privada hay que generar otra y volver a cifrar todo.
- Los cifrados viejos quedan en el historial de git: rotar la llave privada obliga a rotar también las claves.
- Quien tenga la llave privada y acceso al repositorio lee todas las claves; no hay registro de lecturas.
