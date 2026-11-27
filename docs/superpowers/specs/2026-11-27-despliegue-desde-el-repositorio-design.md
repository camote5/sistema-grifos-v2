# Despliegue: la configuración sale del repositorio

**Fecha:** 27/11/26 · **Estado:** aprobado e implementado con el interruptor apagado

> **Decisión del usuario (27/11/26):** «las claves nunca van en la repo, esa es una de las reglas». Se implementó el
> enfoque A **sin** secretos cifrados: las claves siguen solo en el `.env` de cada máquina y las opciones por máquina
> del repositorio no pueden llevarlas (el despliegue se detiene si las encuentra). Lo que este documento dice sobre
> SOPS y `despliegue/secretos/` no se hizo. La guía vigente es `despliegue/README.md`, sección 8.

## Intención

Que un cambio de configuración del despliegue (una variable nueva de un servicio, una regla de nginx, activar el
modelo en la nube en una sede) se haga **con un PR desde cualquier equipo**, igual que hoy un cambio de código, sin
entrar a las máquinas de la demo.

Por qué (usuario, 27/11/26): al activar DeepSeek hubo que planear cambios a mano en `/srv/grifo` de cada máquina.
«Esto no es lo ideal, lo ideal es poder actualizar estos cambios desde cualquier lugar»; «automatizaremos el
despliegue desde el YML, para hacerlo desde la misma Mac».

## Cómo está hoy

- `scripts/autodesplegar.sh` corre por cron en el equipo de la demo desde `/proyectos/despliegue`. Trae `develop` a
  `codigo/`, construye las imágenes, las pasa a cada máquina y hace `docker compose up` con el `compose*.yml` y el
  `.env` que **ya están** en `/srv/grifo` de esa máquina.
- `despliegue/` en el repositorio es una copia de referencia: cambiarla no cambia nada en la demo. El propio script
  que corre es el de `/proyectos/despliegue/scripts`, no el del repositorio.
- Los secretos están solo en el `.env` de cada máquina.

## Metas

1. El `compose` y la configuración de nginx de cada máquina salen de `despliegue/` del commit desplegado.
2. Activar o apagar una opción por máquina (por ejemplo la nube solo en E02) es un cambio en un archivo del repositorio.
3. Un secreto nuevo se puede entregar sin entrar a la máquina y sin quedar legible en el repositorio.
4. Si la configuración nueva no arranca sana, vuelve sola a la anterior, como ya pasa con las imágenes.

## No-metas

- Cambiar cómo se construyen las imágenes o el orden del despliegue.
- Rotar los secretos que ya existen: siguen en el `.env` de cada máquina hasta que se decida migrarlos.
- Alta disponibilidad de `borde` o del equipo físico.

## Anti-metas

- Una clave legible en el repositorio, en una imagen o en un registro.
- Que un PR pueda dejar la demo caída sin vuelta atrás automática.
- Que el repositorio sobrescriba un `.env` de una máquina.

## Enfoques

| Enfoque | A favor | En contra |
|---|---|---|
| **A. El autodespliegue copia la configuración del repositorio a cada máquina, y los secretos nuevos van cifrados en el repositorio (SOPS con age)** (recomendado) | Todo por PR, con historial y revisión; sin servicios nuevos; la llave de descifrado vive solo en el equipo de la demo | Hay que cuidar esa llave; una herramienta nueva |
| B. Secretos en GitHub y un ejecutor propio en el equipo de la demo | Los secretos se editan en la web de GitHub | El ejecutor es una entrada al equipo; reemplaza el autodespliegue actual |
| C. Acceso remoto por Tailscale y cambios a mano | Nada que construir | Sigue siendo manual, sin revisión ni historial |

## Diseño (enfoque A)

- **Archivos por tipo de máquina**, en `despliegue/`: `celda/` (ya existe), `centro/` (`compose.app.yml`, `compose.borde.yml`,
  `nginx.borde.conf`). El autodespliegue los envía a `/srv/grifo` de cada máquina antes del `docker compose up`,
  guardando los anteriores como `*.anterior`.
- **Opciones por máquina**, en un archivo nuevo sin secretos, `despliegue/maquinas/<nombre>.env` (por ejemplo
  `sede-e02.env` con `IA_NUBE_URL` e `IA_NUBE_MODELO`). Se pasa a `docker compose` con un segundo `--env-file`,
  después del `.env` de la máquina, que no se toca.
- **Secretos nuevos**, en `despliegue/secretos/<nombre>.env` cifrado con SOPS (age). El autodespliegue lo descifra en
  el equipo de la demo con una llave que solo existe ahí y lo entrega a la máquina por SSH como un tercer
  `--env-file` de permisos 600. Para cifrar desde cualquier equipo basta la llave pública, que sí va en el repositorio.
- **Vuelta atrás:** si la versión no queda sana, además de las imágenes anteriores se restauran los `*.anterior`.
- **El propio script:** `/proyectos/despliegue/scripts` pasa a ser un enlace a `codigo/despliegue/scripts`, o el
  script se vuelve a ejecutar desde `codigo/` tras el `fetch`, para que también se actualice por PR.
- **Interruptor:** todo lo nuevo se activa con `GRIFO_CONFIG_DESDE_REPO=si` en `/proyectos/despliegue/.env`. Sin él,
  el script se comporta como hoy. Así el cambio se puede fusionar antes de la primera prueba.

## Por confirmar en el equipo de la demo (no se ve desde el repositorio)

1. Qué archivos hay en `/srv/grifo` de `app-a`, `app-b` y `borde`, y con qué nombre (el script usa el `compose.yml`
   por defecto en esas máquinas).
2. Si los `compose` de las máquinas difieren de la copia del repositorio; hay que igualarlos antes de activar el interruptor.
3. Si `/proyectos/despliegue` es un repositorio git o archivos sueltos.

## Primera puesta en marcha

En el equipo de la demo, una sola vez y con alguien mirando: instalar `sops` y `age`, crear la llave, comparar los
`compose` de las máquinas con los del repositorio, activar el interruptor y correr `autodesplegar.sh --forzar`.

## Lo que queda al implementador

Nombres exactos de funciones del script, el formato del registro y las pruebas del script con máquinas simuladas.
