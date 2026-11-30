# Despliegue: una máquina por sede y el centro en alta disponibilidad

**Fecha:** 26/11/26

Cómo está desplegada la demo y **por dónde se conecta cada cosa**: máquinas, puertos, reglas de las entradas y cómo
apuntar la app móvil. El porqué de la arquitectura está en `docs/v2/backend.md` (4.19 a 4.23) y la operación diaria en
`docs/v2/operacion-de-celdas.md`. Aquí no hay ningún secreto: cada máquina tiene los suyos en su `/srv/grifo/.env`.

## 1. Las máquinas

Nueve máquinas virtuales (KVM/libvirt, Ubuntu Server 24.04) en una red privada, `10.10.50.0/24`. Las máquinas se ven
entre sí y salen a internet; **nada entra desde fuera** salvo por los tres enlaces públicos.

| Máquina | Dirección | Qué corre |
|---|---|---|
| `db-a`, `db-b`, `db-c` | 10.10.50.21, .22, .23 | La base del centro: PostgreSQL 17 con Patroni y etcd (una principal, una réplica síncrona, una réplica) |
| `app-a`, `app-b` | 10.10.50.31, .32 | Los servicios del centro, por duplicado: `ms-central`, `ms-precios`, analítica |
| `borde` | 10.10.50.40 | La entrada del centro (reparte entre `app-a` y `app-b`) y el asistente |
| `sede-e01` | 10.10.50.11 | Celda E01: gateway con panel y terminal, API, analítica, asistente y su base |
| `sede-e02` | 10.10.50.12 | Celda E02 |
| `sede-e03` | 10.10.50.13 | Celda E03 (vacía) |

El modelo de lenguaje del asistente corre en el equipo anfitrión (`10.10.50.1:11434`), donde está la tarjeta gráfica.

## 2. Enlaces públicos

Los publica Tailscale Funnel del equipo anfitrión (HTTPS; el certificado lo pone Tailscale).

| Enlace | Va a | Para quién |
|---|---|---|
| `https://camo-system-product-name.tail89e92f.ts.net:10000` | `borde:8090` | **El dueño y su app móvil** (todas las sedes) |
| `https://camo-system-product-name.tail89e92f.ts.net` | `sede-e01:8088` | Administrador y terminales de E01 |
| `https://camo-system-product-name.tail89e92f.ts.net:8443` | `sede-e02:8088` | Administrador y terminales de E02 |

E03 no tiene enlace público (Funnel solo admite los puertos 443, 8443 y 10000): `http://10.10.50.13:8088` desde el
equipo anfitrión.

## 3. Puertos internos

Solo en la red privada. Ninguno se publica a internet.

| Máquina | Puerto | Servicio | Quién lo usa |
|---|---|---|---|
| `sede-eNN` | 8088 | Gateway de la sede | El enlace público de la sede |
| `sede-eNN` | 8081 | API de la sede, directa | El centro: avisos de precios, puerta del dueño y asistente |
| `borde` | 8090 | Gateway del dueño | El enlace público `:10000` |
| `borde` | 8083 | → `ms-central` | Las sedes: latido y envío de eventos |
| `borde` | 8082 | → `ms-precios` | Las sedes: consulta de precios |
| `app-a`, `app-b` | 8083, 8082, 8000 | `ms-central`, `ms-precios`, analítica | Solo `borde` |
| `db-*` | 5432 | PostgreSQL | `app-a` y `app-b` (reciben los tres nodos y usan el principal) |
| `db-*` | 8008, 2379, 2380 | Patroni y etcd | Los propios nodos de la base |
| anfitrión | 11434 | Modelo de lenguaje | Los asistentes |

## 4. Reglas de la entrada del dueño (`borde`, `centro/nginx.borde.conf`)

### A dónde va cada ruta

| Ruta | Va a | Notas |
|---|---|---|
| `POST /api/v1/auth/login` | `ms-central` | Límite de ingreso |
| `GET /api/v1/reportes/diario`, `semanal`, `mensual` | Analítica del centro | Se reescribe a `/analitica/v1/reportes/…` |
| `GET /api/v1/asistente/historial`, `POST /api/v1/asistente/novedades/revisar` | Asistente | Espera hasta 90 s; límite general (no el del asistente): las novedades se piden cada 20 s por pantalla abierta |
| `/api/v1/asistente/…` (lo demás) | Asistente | Espera hasta 90 s |
| `/api/v1/…` (todo lo demás) | `ms-central` | Monitoreo, bloqueo, series, combustibles, precios por sede, panorama, sedes, novedades (`GET /api/v1/novedades`) |
| `/analitica/…` | Analítica del centro | |
| `/central/api/…`, `/precios/api/…` | `ms-central`, `ms-precios` | Las mismas API con su prefijo, que se quita |
| `/version.json` | Archivo | Qué commit está desplegado |

### Qué se rechaza con 404

`/api/v1/celdas/…` y `/central/api/v1/celdas/…` (lo que las sedes le dicen al centro va por la red privada),
`/actuator`, `/analitica/salud`, `/api/v1/asistente/salud` y cualquier otra ruta.

### Límites (por dirección IP; al pasarlos responde 429)

| Qué | Límite | Ráfaga |
|---|---|---|
| Ingreso (`/api/v1/auth/login`) | 5 por minuto | 5 |
| Asistente (sin el historial ni `novedades/revisar`) | 10 por minuto | 5 |
| Todo lo demás (con el historial y `novedades/revisar` del asistente) | 20 por segundo | 40 |

Además `ms-central` hace esperar 15 minutos a la cuenta del dueño tras 5 contraseñas fallidas seguidas.

### Otras reglas

- Cuerpo de hasta 1 MB. Espera de 30 s (90 s el asistente). Solo HTTPS hacia afuera.
- Si `app-a` o `app-b` no responde, la entrada la aparta 10 s y usa la otra; una petición que falla por conexión se
  reintenta sola en la otra.
- Cabeceras de seguridad en todas las respuestas (`celda/nginx/seguridad.conf`).

Las entradas de las sedes (`celda/nginx/nginx.conf`) tienen los mismos límites, con el ingreso por PIN y la activación
de terminales dentro del límite de ingreso.

## 5. Conectar la app móvil

**En `movil/local.properties`** (no se sube al repositorio):

```properties
api.base.url=https://camo-system-product-name.tail89e92f.ts.net:10000/
```

**Cuenta:** la del dueño en el centro. La contraseña no está en el repositorio: está en el equipo de la demo, en
`/proyectos/despliegue/estado/credenciales-centro.txt`. Se cambia con `POST /api/v1/auth/clave` `{actual, nueva}`.

**Sesión:** `POST /api/v1/auth/login` responde `{token, tipo, expiraEnSegundos, usuario}`; el token dura 8 horas y va
en `Authorization: Bearer`. Mientras siga vigente se cambia por uno nuevo con `POST /api/v1/auth/renovar`.

### Las rutas que usa la app y qué responde el centro

| Ruta | Responde | Lo que cambia respecto de hablar con una sede |
|---|---|---|
| `GET /api/v1/monitoreo/resumen` | Las sedes reunidas, en vivo | `estaciones` y `detalle` son las sedes |
| `GET /api/v1/monitoreo/estaciones/{id}` | Una sede en vivo | `{id}` es el id de la sede |
| `POST /api/v1/estaciones/{id}/bloqueo` | Bloquea o desbloquea | Queda como orden y además se aplica en el acto si la sede responde |
| `GET /api/v1/reportes/diario`, `semanal`, `mensual` | Reportes | `estacionId` es el id de la sede; sin él, todas. Sin la sección `inventario` |
| `GET /api/v1/reportes/serie`, `serie/dias` | Ventas por día | Hasta 92 días |
| `GET /api/v1/productos` | Combustibles del catálogo | `id` es el número del código (`002` → 2); `precioVigente` va en nulo |
| `GET /api/v1/productos/{id}/precios-por-estacion` | El precio en cada sede | Una fila por sede que responda |
| `GET /api/v1/productos/{id}/precios` | Historial | **Vacío** en el centro |
| `PUT /api/v1/productos/{id}/precio` | **409** | Los precios los publica `ms-precios` (`/precios/api/v1/precios/…`) |
| `GET /api/v1/precios/panorama` | Señales, pronóstico y alertas de precios | Si `ms-precios` no responde: `disponible: false` |
| `POST /api/v1/asistente/preguntar` | Respuesta del asistente | La sede va en `sede` o nombrada en la pregunta («…en E02») |

**Ids de las sedes** (`estacionId`): los da `GET /central/api/v1/sedes` en el campo `id`. Hoy: E01 = 1, E02 = 2, E03 = 3.

### Lo que la app debe tolerar

- **Una sede sin conexión** no hace fallar el resumen: aparece con lo último que sincronizó, sus listas de islas,
  cajas y últimas ventas vacías, y una alerta que empieza con «Sin conexión con la sede». En ese caso
  `ayerMismaHora` y `variacion` del resumen van en nulo.
- **429**: demasiadas peticiones desde esa IP. Reintentar con espera, no en bucle.
- **El centro espera a las sedes 6 s como mucho**; la app corta a los 15 s.
- **Tras un despliegue**, el centro puede tardar unos segundos en atender.
- Los errores van en RFC 9457 (`title`, `status`, `detail`).

## 6. Qué hay en esta carpeta

| Carpeta | Contenido |
|---|---|
| `vm/` | La red (`red-grifo.xml`), crear y borrar una máquina, y la lista de máquinas |
| `celda/` | Lo que corre en la máquina de una sede: `compose.yml`, `compose.vm.yml` (lo que cambia por estar en una máquina), su entrada (`nginx/`) y el script de su usuario de analítica |
| `centro/` | `compose.app.yml` (`app-a` y `app-b`), `compose.borde.yml` y `nginx.borde.conf` (`borde`), y ejemplos de Patroni y etcd de un nodo de la base, sin contraseñas |
| `imagenes/` | Los `Dockerfile` con que se construye cada servicio. **Son los que usa la demo** (desde el 27/11/26): el autodespliegue construye con estos, no con copias propias, así que un cambio aquí se despliega al llegar a `develop` |
| `scripts/` | Autodespliegue, respaldo, estado y las funciones comunes para hablar con las máquinas |

Salvo `imagenes/`, son una **copia de referencia** de lo que corre en la demo, tomada el 26/11/26 (`celda/compose.yml` y
`scripts/autodesplegar.sh`, el 27/11/26). La demo se opera desde
`/proyectos/despliegue` en su equipo; si se cambia allá, hay que traer el cambio aquí.

## 7. Cómo aguanta una caída

Probado el 26/11/26:

| Se provocó | Resultado |
|---|---|
| Apagar de golpe la máquina con la base principal del centro | 26 s sin atender; otra pasó a principal sola; ningún dato perdido |
| Apagar de golpe una máquina de servicios del centro | 2 de 50 peticiones fallaron; la otra siguió atendiendo |
| Apagar los servicios del centro 2 minutos con las sedes vendiendo | 0 errores en ventas; al volver, cuadre exacto |
| Reiniciar el equipo anfitrión | A los 2 minutos todo estaba en marcha solo |

**Lo que no está duplicado:** `borde`, el asistente y, sobre todo, el equipo físico: todo corre en un solo PC. Las
tareas programadas de `ms-precios` corren en `app-a` y en `app-b`, con un candado en la base para que cada pasada la
haga una sola (docs/v2/backend.md 4.17).

Pruebas de carga y sus resultados: `test-rendimiento/resultados/`.

## 8. La configuración sale del repositorio

Desde el 27/11/26 el autodespliegue puede llevar a cada máquina su `compose`, su nginx y sus opciones **desde el commit
que despliega**, para que un cambio de configuración se haga con un PR desde cualquier equipo. Está apagado hasta que
se encienda en el equipo de la demo (ver «Puesta en marcha»); apagado, todo sigue como en las secciones anteriores.

### Qué viaja y qué no

| Qué | De dónde sale | Se cambia con |
|---|---|---|
| `compose` y nginx de cada máquina | `celda/` y `centro/` de este repositorio | un PR |
| Opciones por máquina que no son secretas | `maquinas/<nombre>.env` (el nombre de `vm/maquinas.txt`) | un PR |
| El propio script de despliegue | `scripts/` | un PR |
| Claves nuevas (hoy, la del modelo en la nube) | `secretos/`, **cifradas** (ver «Claves cifradas») | un PR |
| Claves y contraseñas que ya tenía cada máquina | el `/srv/grifo/.env` de cada máquina | a mano, en la máquina. **Nunca van en claro en el repositorio** |

- Las opciones de `maquinas/<nombre>.env` se pasan a `docker compose` **antes** que el `.env` de la máquina: si una
  variable está en los dos, gana la de la máquina.
- Un archivo de `maquinas/` con una línea que parezca una clave (`…CLAVE…`, `…PASSWORD…`, `…SECRET…`, `…TOKEN…`,
  `…PRIVADA…`, `…_KEY…` con valor) **detiene el despliegue** de esa versión y se nombra la variable en el registro,
  nunca su valor.
- En cada máquina queda lo anterior en `/srv/grifo/.config-anterior`. Si el `compose` nuevo no es válido se repone en el
  acto; si la versión no arranca sana, el autodespliegue vuelve al commit anterior, con su configuración.
- El `.env` de la máquina no se copia ni se cambia; solo se mira qué variables trae, para avisar si alguna tapa a una
  clave del repositorio.

### Ejemplo: el modelo en la nube del asistente en una sede

1. Una vez, en la máquina de la sede: agregar `IA_NUBE_CLAVE=<clave>` a `/srv/grifo/.env`.
2. En el repositorio: `maquinas/sede-e02.env` con `IA_NUBE_URL` e `IA_NUBE_MODELO` (ya está). Cambiar de modelo o de
   proveedor, o apagarlo borrando el archivo, es un PR.

### Claves cifradas

Una clave se sube **cifrada con [`age`](https://github.com/FiloSottile/age)**, un archivo por clave, y el
autodespliegue la descifra y la deja en la máquina. La llave privada está solo en el equipo de la demo; para cifrar
basta la pública, `secretos/llave-publica.txt`, así que se hace desde cualquier equipo.

| Archivo | A qué máquinas llega |
|---|---|
| `secretos/todas/<VARIABLE>.age` | a todas las que tienen servicios (sedes, `app-a`, `app-b`, `borde`) |
| `secretos/<nombre>/<VARIABLE>.age` | solo a esa (el nombre de `vm/maquinas.txt`); si está en los dos, gana este |

**Agregar o cambiar una clave** (`age` se instala con `brew install age` o `apt install age`):

```bash
cd despliegue
mkdir -p secretos/todas
age -r "$(grep '^age1' secretos/llave-publica.txt)" -o secretos/todas/IA_NUBE_CLAVE.age
# pegar el valor, Enter y Ctrl+D. Después: commit y PR.
```

**Quitarla:** borrar el archivo con un PR; en el siguiente despliegue los servicios dejan de recibirla. Una copia
queda un despliegue más en `/srv/grifo/.config-anterior/secretos.env` de la máquina (permiso 600).

- El nombre del archivo es la variable (`MAYUSCULAS_Y_GUIONES_BAJOS.age`) y el valor es una sola línea, sin comilla
  simple, sin retorno de carro y sin espacios al inicio ni al final. El servicio solo la recibe si su `compose` nombra esa variable.
- En la máquina queda `secretos.env` (permiso 600). `docker compose` lee `maquina.env`, después `secretos.env` y al
  final el `.env`: **si la máquina ya tiene esa variable en su `.env`, gana la de la máquina, aunque esté vacía.** El
  registro lo avisa con el nombre de la variable; para que mande el repositorio hay que quitar esa línea del `.env`.
- Todas las claves se descifran **antes de construir y de tocar ninguna máquina**: si un archivo no se puede descifrar
  o no cumple lo anterior, esa versión no se despliega y el registro nombra el archivo, nunca el valor.
- Las pruebas del CI rechazan un `.age` que no esté cifrado, uno suelto en `secretos/` y una carpeta que no sea
  `todas` ni una máquina con servicios.
- La llave privada es `/proyectos/despliegue/llave-secretos.txt` (permiso 600; otra ruta con `GRIFO_LLAVE_SECRETOS`
  en el `.env` de esa carpeta). git ignora ese nombre de archivo. **Hay que guardar una copia fuera de ese equipo**: si se pierde, se genera otra
  (`age-keygen -o llave-secretos.txt`), se actualiza `secretos/llave-publica.txt` y se vuelve a cifrar todo.
- **Al cambiar la llave privada no hay vuelta atrás automática**: el commit anterior tiene las claves cifradas para
  la llave vieja. Conviene conservar la vieja hasta que un despliegue con la nueva quede sano.
- Depurar con `bash -x` muestra los valores descifrados en la traza: no hacerlo con el registro compartido.
- Los cifrados viejos quedan en el historial de git: si la llave privada se filtra, hay que cambiar la llave **y**
  todas las claves. Quien tiene la llave privada y el repositorio lee todas las claves.
- No reemplaza a un gestor de secretos: en un despliegue en la nube lo correcto es el del proveedor.

### Puesta en marcha (una sola vez, en el equipo de la demo)

Hasta hacer estos pasos, fusionar un cambio de `celda/`, `centro/` o `maquinas/` no cambia nada en la demo.

1. **Comparar** lo que corre con lo que hay aquí, máquina por máquina. Lo que difiera se trae al repositorio con un PR
   antes de seguir: al encender, el repositorio manda.
   ```bash
   cd /proyectos/despliegue && source codigo/despliegue/scripts/vm.sh
   while read -r nombre ip tipo _; do [[ $tipo == db ]] && continue
     while read -r de a; do
       en_vm "$ip" "cat /srv/grifo/$a" </dev/null | diff -q - "codigo/despliegue/$de" >/dev/null || echo "DIFIERE $nombre: $a"
     done < <(config_de "$tipo")
   done < <(maquinas)
   ```
   La tabla de qué archivo va a qué máquina (`config_de`, en `scripts/vm.sh`) se dedujo de los `compose`; este paso
   también la confirma.
2. **Usar los scripts del repositorio**, enlazándolos **uno por uno**. No se enlaza la carpeta entera: la demo tiene
   scripts propios que no están aquí (`historial-simulado.sh`, `alta-de-sede.sh`, el simulador de tanques del cron…)
   y quedarían fuera de alcance.
   ```bash
   cp -a scripts scripts.anterior
   for f in autodesplegar.sh vm.sh respaldo.sh estado.sh analitica-centro.sh; do ln -sfn ../codigo/despliegue/scripts/$f scripts/$f; done
   ln -sfn ../codigo/despliegue/vm/maquinas.txt vm/maquinas.txt
   ```
   El cron no cambia. Desde ese momento la lista de máquinas también es la del repositorio (`vm/maquinas.txt`): si la
   de `/proyectos/despliegue/vm` tiene algo distinto, se trae aquí antes. Un script nuevo en `scripts/` que la demo
   deba usar necesita su enlace, una vez.
3. **Encender**: agregar `GRIFO_CONFIG_DESDE_REPO=si` a `/proyectos/despliegue/.env`.
4. **Probar**: `./scripts/autodesplegar.sh --forzar` y mirar `logs/autodespliegue.log` y `./scripts/estado.sh`.

Para apagarlo: quitar la línea del paso 3. Cada máquina se queda con la última configuración que recibió.

**Hecho en la demo el 27/11/26** (despliegue forzado de `70fc480`, sano; las seis máquinas quedaron con la configuración
de este repositorio). Lo que sigue fuera del repositorio:

- Las claves y contraseñas que ya estaban en el `.env` de cada máquina (las nuevas van cifradas, ver «Claves cifradas»).
- El `compose` con que se **construyen** las imágenes en el equipo de la demo (`/proyectos/despliegue/compose.yml` y
  `compose.centro.yml`): es una copia de `celda/compose.yml`; solo importa si cambia cómo se construye una imagen
  fuera de su `Dockerfile`.
- Los scripts propios de la demo que no están en `scripts/`.

Un `docker compose` **a mano** en una máquina lleva `--env-file maquina.env --env-file secretos.env --env-file .env`; sin eso, el contenedor
se recrea sin las opciones del repositorio.

**Orden al actualizar: primero el centro, después las sedes** (el autodespliegue ya va en ese orden). Una sede
actualizada antes que el centro da por enviadas las novedades que genera mientras tanto y nunca le llegan al dueño
(docs/v2/backend.md 4.21 y 4.29).

**Después de actualizar, recargar nginx en el `borde` y en cada sede.** Copiar la configuración no recrea el
contenedor, y nginx sigue con la que leyó al arrancar: sin recargarlo, una ruta nueva (como
`/api/v1/asistente/novedades/revisar`) cae en el límite del asistente, 10 por minuto, y el panel recibe 429.

```bash
cd /proyectos/despliegue && source codigo/despliegue/scripts/vm.sh
en_vm 10.10.50.40 "docker exec grifo_centro_nginx nginx -s reload" </dev/null      # borde
while read -r nombre ip tipo prefijo; do [[ $tipo == celda ]] || continue
  en_vm "$ip" "docker exec grifo_${prefijo}_nginx nginx -s reload" </dev/null || echo "FALLÓ $nombre"
done < <(maquinas)
```

### Pruebas

`bash despliegue/scripts/pruebas/probar_config.sh` (sin máquinas ni Docker). Corren en el CI con cada cambio de
`despliegue/`. No prueban el despliegue real: eso es el paso 4 de la puesta en marcha.

## 9. E03 envía sus comprobantes al beta de SUNAT

Solo `sede-e03` (`maquinas/sede-e03.env`: `GRIFO_PSE=sunat` y `GRIFO_SUNAT_CERTIFICADO=/certificado/grifo-prueba.p12`).
Las demás sedes siguen con `GRIFO_PSE` simulado. El envío es directo desde la API de la celda (docs/v2/backend.md 4.4),
al ambiente **beta** de SUNAT, que no tiene valor tributario.

- `celda/compose.yml` pasa a la API `GRIFO_SUNAT_URL`, `GRIFO_SUNAT_URL_CONSULTA`, `GRIFO_SUNAT_USUARIO`,
  `GRIFO_SUNAT_CLAVE`, `GRIFO_SUNAT_CERTIFICADO` y `GRIFO_SUNAT_CERTIFICADO_CLAVE`. Una variable **vacía** pisa el valor
  por defecto de la API (Spring toma la cadena vacía), así que la URL, el usuario y la clave llevan en el `compose` los
  valores públicos del beta (`MODDATOS`/`MODDATOS`); solo el certificado, su clave y la URL de consulta van vacíos por
  defecto. Una sede que pase a producción define su URL, usuario SOL secundario y clave en su `maquina.env` / `.env`.
- El `compose` monta `./certificado` de la máquina (`/srv/grifo/certificado`) como `/certificado`, de solo lectura, en
  **todas** las celdas. El despliegue con la configuración desde el repositorio (sección 8) crea la carpeta vacía; si no
  está encendido, hay que crearla a mano (`mkdir -p /srv/grifo/certificado`), porque Docker la crearía como `root`.
- La API corre en el contenedor como el usuario `grifo` (uid 10001, `despliegue/imagenes/api/Dockerfile`): el `.p12`
  debe ser legible por él (`chmod 644`, o `chown 10001`). El certificado **no** va en el repositorio.

### Generar el certificado de prueba

El beta acepta un certificado autofirmado (docs/v2/backend.md 4.4). Con `keytool`, en cualquier equipo con Java:

```bash
keytool -genkeypair -alias grifo -keyalg RSA -keysize 2048 -storetype PKCS12 -validity 365 \
  -dname "CN=GRIFO PRUEBA" -keystore grifo-prueba.p12
# pide la clave del .p12 (la que irá en GRIFO_SUNAT_CERTIFICADO_CLAVE)
scp grifo-prueba.p12 grifo@10.10.50.13:/srv/grifo/certificado/
ssh grifo@10.10.50.13 chmod 644 /srv/grifo/certificado/grifo-prueba.p12
```

### La clave del certificado (secreto)

`GRIFO_SUNAT_CERTIFICADO_CLAVE` **no** va en `sede-e03.env` (el despliegue lo rechaza). Dos caminos:

1. Cifrada con age, solo para E03 (sección 8, «Claves cifradas»):
   `age -r "$(grep '^age1' secretos/llave-publica.txt)" -o secretos/sede-e03/GRIFO_SUNAT_CERTIFICADO_CLAVE.age`
2. A mano, en `/srv/grifo/.env` de `sede-e03`: `GRIFO_SUNAT_CERTIFICADO_CLAVE=<clave>`.

Sin la clave o sin el `.p12` la API arranca igual, pero los comprobantes esperan sin firmar y hay alerta. Tras
poner el `.p12` y la clave hay que recrear la API (`docker compose … up -d api`, con los `--env-file` de la sección 8).
