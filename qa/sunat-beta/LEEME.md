# Guion de escenarios contra el beta de SUNAT

## Para qué sirve

La sede de pruebas **E03** envía sus comprobantes al ambiente beta de SUNAT. Este guion provoca, de forma repetible,
los casos que el asistente del dueño debe **avisar** (cola de envíos, SUNAT que no atiende, comprobantes en duda,
plazos vencidos, ventas parecidas) y deja escrito qué aviso se espera en cada uno. Sirve para comprobar de punta a
punta lo que la API cuenta en `GET /api/v1/comprobantes/envios` (docs/v2/backend.md 4.4 y 4.8) y lo que el asistente
dice a partir de eso.

Los escenarios con venta los corre `escenarios.py`; los de red y de certificado son **pasos manuales** dentro de la
máquina de la sede de pruebas (más abajo).

## Requisitos

- Una sede de pruebas con la API en modo celda y `GRIFO_PSE=sunat` (envío directo al beta, con firma local). Las
  variables `GRIFO_SUNAT_*` (URL del beta, usuario y clave `MODDATOS`, ruta del `.p12` y su clave) y los datos de la
  empresa (`PUT /api/v1/empresa`) deben estar puestos: sin ellos todo queda en cola con `FALTAN_DATOS_EMPRESA` o
  `SIN_FIRMAR`. Detalle en docs/v2/backend.md 4.4 y en `despliegue/README.md` sección 9 (E03 envía al beta: `GRIFO_PSE=sunat`, certificado en `/certificado`, su clave).
- La sede cargada con `datos/semillas/banco_de_celda.py`, que deja dos archivos fuera del repositorio:
  `--estado` (credenciales de las terminales activadas) y `--salida` (PIN de los operadores). Este guion **no activa
  terminales ni crea operadores**: usa los de esos archivos.
- Python 3.10 o superior (solo biblioteca estándar) y la clave del administrador: se pide al ejecutar o llega por
  `GRIFO_SEMILLA_ADMIN_CLAVE`. Ninguna credencial va al repositorio; no subas los archivos de estado ni de PIN.
- El beta responde 401 a dos envíos con menos de unos 3 s de separación: por eso `normales` espacia las ventas.
  `rafaga` justamente lo provoca.

## Cómo correr cada escenario

Opciones comunes: `--api <url>` (la API de la sede), `--usuario <admin>`, `--estado <archivo>`,
`--credenciales <archivo>`, `--sede E03` (por defecto), `--operador <usuario>` (por defecto, el primero del archivo) e
`--isla <código>` (por defecto, la última isla con terminal activada en `--estado`). Los importes salen al azar en cada
corrida, así que repetir un escenario no choca con la regla de venta parecida (409 `VENTA_PARECIDA`, 120 s).

```sh
export GRIFO_SEMILLA_ADMIN_CLAVE='<clave del administrador>'     # o se pide al ejecutar
ARGS="--api http://127.0.0.1:8090 --usuario <admin> --estado estado-banco-de-celda.json --credenciales credenciales-banco-de-celda.txt"

python3 qa/sunat-beta/escenarios.py $ARGS --escenario normales
python3 qa/sunat-beta/escenarios.py $ARGS --escenario rafaga --cantidad 8
python3 qa/sunat-beta/escenarios.py $ARGS --escenario ruc-inexistente
python3 qa/sunat-beta/escenarios.py $ARGS --escenario duplicada --importe 20.00 --operador <usuario>
python3 qa/sunat-beta/escenarios.py --escenario plazo-vencido
```

Para guardar lo que imprime: `... | tee qa/sunat-beta/resultados/<escenario>-<fecha>.txt`.

| Escenario | Qué hace |
|---|---|
| `normales` | 1 factura (a un RUC), 2 boletas y la nota de crédito de una boleta (anulación). Importes distintos y 4 s entre ventas. Antes de anular espera (hasta 90 s) a que la boleta esté `ACEPTADO`. Al final imprime el estado de cada comprobante tras esperar hasta 90 s. |
| `rafaga` | `--cantidad N` (8) ventas seguidas, sin espera. Imprime cuántas quedaron aceptadas y cuántas en cola con su `mensajeRespuesta`, y el resumen de `GET /comprobantes/envios` (incluidas las `causas`). |
| `ruc-inexistente` | Factura a un RUC con dígito verificador válido pero inexistente (`--ruc` para otro). Si la API lo rechaza al verificar el documento, lo informa y termina sin error; si lo acepta, espera e imprime lo que respondió SUNAT. |
| `duplicada` | Venta en efectivo de `--importe` (20.00) y enseguida otra igual: la manda con `confirmaParecida: false` (como la terminal) y comprueba el 409 `VENTA_PARECIDA`, la reenvía con `confirmaParecida: true` y el mismo uuid, y cierra la caja declarando el efectivo sin contar la segunda venta (faltante = importe). `--sin-cerrar` deja la caja abierta; `--sin-confirmar-en-terminal` manda la segunda sin el campo, como un cliente que no conoce la confirmación: la API no pregunta y la venta queda sin marcar (sirve también con una API anterior a esta rama). Conviene un `--operador` sin caja abierta, para que la caja sea recién abierta: si ya tenía una, el guion lo avisa y sigue en ella. |
| `plazo-vencido` | **No ejecuta nada**: imprime el SQL para pegar en `psql`. Ver más abajo. |

Los escenarios con venta dejan la caja del operador abierta (salvo `duplicada`, que la cierra). Son datos de una sede
de pruebas: no los corras contra una sede real.

## Escenario `plazo-vencido` (SQL, solo en la sede de pruebas)

`GET /comprobantes/envios` cuenta como **vencido** un comprobante en cola (o rechazado) cuando
`fecha_emision + plazo + 1 día` ya pasó: la factura y su nota tienen 3 días; la boleta y su nota, 7. El cálculo usa
**solo `comprobante.fecha_emision`**: `proximo_intento`, `enviado_en` y `respondido_en` no intervienen, así que basta
retrasarla 8 días (cubre ambos plazos).

1. Deja a la API **sin poder enviar** (paso manual 1 o 4) y genera ventas (`normales` o `rafaga`): quedan `PENDIENTE`
   o `ENVIADO`. Si la API pudiera enviar, el SQL no tendría nada que retrasar y, peor, los comprobantes retrasados
   se entregarían.
2. `python3 qa/sunat-beta/escenarios.py --escenario plazo-vencido` imprime el SQL (`UPDATE comprobante SET
   fecha_emision = fecha_emision - interval '8 days'` solo de los comprobantes en cola emitidos hoy). Pégalo en el
   `psql` de la base de la **sede de pruebas** (nunca otra) y confirma con `COMMIT;` tras ver cuántas filas cambió.
3. Comprueba en `GET /comprobantes/envios` que `vencidos` los lista y revisa el aviso del asistente.

Efecto en lo ya firmado: el XML firmado se guarda una sola vez (`comprobante_archivo`) y es el que se reenvía; mover
`fecha_emision` **no cambia ese XML** (conserva la fecha original), solo lo que ve la API. Los comprobantes que aún
no se firmaron (por ejemplo, sin certificado) se firmarán después con la fecha retrasada y SUNAT podría rechazarlos
por fuera de plazo. Para volver atrás, el SQL impreso trae (comentado) el `UPDATE` de vuelta, con un predicado que sí encuentra las filas
ya retrasadas (en cola y emitidas hace 8 días). **No pegues el `UPDATE` de ida dos veces**: las mueve 16 días.

## Pasos manuales de red y de certificado

Se hacen **dentro de la máquina de la sede de pruebas** (con `sudo`) y siempre se deshacen al terminar. Antes de
cada uno anota la hora: sirve para cruzarla con lo que diga el asistente. Después de deshacerlo, la cola se entrega
sola en el siguiente ciclo del emisor (o con `POST /comprobantes/{id}/reintentar`).

**Probado en E03 el 29/11/26 (resultados/2026-11-29-informe.md):** el corte 1A con `iptables` y el paso 4 (sin
certificado). **El beta cambia de dirección** (se vieron tres en veinte minutos): resuelve el nombre varias veces
antes de cortar y repite el paso si la cola se entrega sola. Para el paso 4 basta `docker restart` del contenedor de
la API. Los pasos con `tc` y `nsenter` (1B, 1C y 2) siguen **sin probar**.

La API de la celda está en cuatro redes de Docker (`despliegue/celda/compose.yml`): `datos` (PostgreSQL), `interna`
(nginx, analítica, IA: por ahí llegan las terminales), `enlace` (el centro) y `salida`, la única con salida a internet.
Cada red es una interfaz distinta dentro del contenedor. Por eso **no sirve** poner `netem loss 100%` en el qdisc raíz
de cualquier interfaz del contenedor: si es la de `datos` o `interna`, la API pierde la base o las terminales, queda
inservible y no se produce `SIN_RESPUESTA`. Hay tres formas, de la más segura a la menos:

### 1. Sin salida a internet (esperado: `SIN_RESPUESTA`)

**1A. RECOMENDADA: `iptables` en `DOCKER-USER` contra el host de SUNAT.** Bloquea solo lo que los contenedores envían al
beta; la base, las terminales, el centro, el SSH y el resto del tráfico no se tocan.

```sh
getent ahostsv4 e-beta.sunat.gob.pe | awk '{print $1}' | sort -u > /tmp/ips-beta-sunat.txt
for ip in $(cat /tmp/ips-beta-sunat.txt); do sudo iptables -I DOCKER-USER -d $ip -p tcp --dport 443 -j DROP; done   # cortar
for ip in $(cat /tmp/ips-beta-sunat.txt); do sudo iptables -D DOCKER-USER -d $ip -p tcp --dport 443 -j DROP; done   # restaurar
```

La lista de IP se guarda para que la reversa borre exactamente lo que se puso aunque el DNS cambie. Con `DROP` la
conexión espera hasta el tiempo de espera de la API: es lo que produce `SIN_RESPUESTA`. Comprueba con
`sudo iptables -S DOCKER-USER` que las reglas están (o ya no).

**1B. `tc` solo en la interfaz de la red `salida` del contenedor.** Límite: corta todo lo que la API envía por `salida`,
no solo SUNAT; también la consulta de DNI/RUC (esa red existe para ambas cosas). No toca la base ni las terminales
porque van por otras interfaces. El nombre del contenedor sale de `docker ps` (por ejemplo `grifo_e03_api`).

```sh
PID=$(docker inspect -f '{{.State.Pid}}' grifo_e03_api)
docker network ls | grep salida                                   # el nombre real de la red (p. ej. grifo-e03_salida)
docker network inspect -f '{{range .IPAM.Config}}{{.Subnet}}{{end}}' <red-salida>    # su subred
sudo nsenter -t $PID -n ip -o -4 addr show                        # la interfaz ethN cuya IP cae en esa subred
sudo nsenter -t $PID -n tc qdisc add dev <ethN-de-salida> root netem loss 100%   # cortar
sudo nsenter -t $PID -n tc qdisc del dev <ethN-de-salida> root                   # restaurar
```

Antes de cortar confirma que la interfaz elegida es la de `salida` y no otra: la subred de `datos`, `interna` y
`enlace` NO debe ser la de esa interfaz. Recrear el contenedor cambia el `PID` y borra el corte.

**1C. `tc` en el host (peligroso, solo con consola local).** Halla la interfaz con `ip route get 1.1.1.1` (el nombre tras
`dev`, por ejemplo `enp1s0`).

```sh
sudo tc qdisc add dev <interfaz> root netem loss 100%     # cortar
sudo tc qdisc del dev <interfaz> root                     # restaurar
```

Descarta **todo** el tráfico que sale de esa interfaz, incluida tu sesión SSH si entra por ella: te quedas sin acceso y
sin poder restaurar. Si lo usas, programa antes la reversa: `sudo sh -c 'sleep 120; tc qdisc del dev <interfaz> root' &`.

Con cualquiera: haz ventas (`normales`: quedarán `PENDIENTE`), espera un ciclo del emisor y mira
`GET /comprobantes/envios`: `causas` con `SIN_RESPUESTA`. Restaura y comprueba que se entregan.

### 2. Retardo de 3 segundos

Mismo criterio. El retardo de **solo SUNAT** se hace con un qdisc `prio` y un filtro por destino (dentro del contenedor,
en la interfaz de `salida` de 1B; sirve también en el host con su interfaz). Es la opción recomendada porque no retrasa
la base ni las terminales:

```sh
IP=$(getent ahostsv4 e-beta.sunat.gob.pe | awk '{print $1}' | sort -u | head -1)   # si hay varias IP, repite el filtro con cada una
sudo nsenter -t $PID -n tc qdisc add dev <ethN-de-salida> root handle 1: prio
sudo nsenter -t $PID -n tc qdisc add dev <ethN-de-salida> parent 1:3 handle 30: netem delay 3000ms
sudo nsenter -t $PID -n tc filter add dev <ethN-de-salida> protocol ip parent 1:0 prio 3 u32 match ip dst $IP/32 flowid 1:3
sudo nsenter -t $PID -n tc qdisc del dev <ethN-de-salida> root          # restaurar (borra también el hijo y el filtro)
```

Más simple, con el límite de 1B (retrasa todo lo que sale por `salida`; no toca la base ni las terminales):
`sudo nsenter -t $PID -n tc qdisc add dev <ethN-de-salida> root netem delay 3000ms` y su reversa
`... tc qdisc del dev <ethN-de-salida> root`. En el host, el mismo `netem delay 3000ms` sobre la interfaz (1C) vuelve
lento el SSH. El `prio` reparte por defecto los paquetes sin filtro a las bandas 1 y 2, sin retardo.

Con los tiempos de la API (`grifo.sunat.tiempo-respuesta`, 20 s por defecto) el envío tarda pero se completa; sirve para
ver cuánto tarda una venta en confirmarse y que la venta nunca espera a SUNAT.

### 3. Corte justo después de enviar (esperado: en duda)

Se busca que SUNAT reciba el comprobante pero la API no vea la respuesta, para que quede `en_duda_desde` y se cuente
en `enDuda` (docs/v2/backend.md 4.4). Cómo intentarlo: lanza una venta y, apenas la API la registra, corta con 1A o
1B (sin esperar el ciclo de reintento); restaura a los pocos segundos. Hazlo varias veces: la ventana
es de milisegundos. **Puede no reproducirse en el beta**: sin servicio de consulta de CDR (`GRIFO_SUNAT_URL_CONSULTA`
vacío en el beta) la API no confirma el resultado, pero el beta responde tan rápido que casi siempre la respuesta
llega antes del corte. Si no ocurre, la cobertura de este caso queda en las pruebas automáticas de la API.

### 4. Sin certificado (esperado: `SIN_FIRMAR`)

Sin el `.p12` la API arranca y vende, pero no firma: los comprobantes quedan en cola. El certificado lo indica
`GRIFO_SUNAT_CERTIFICADO` (ruta dentro del contenedor, montada desde el equipo). Ubica el archivo en el equipo y
renómbralo; luego **recrea** el contenedor de la API (reiniciar no basta si el archivo se monta al crearlo):

```sh
mv /srv/grifo/certificado/grifo-prueba.p12 /srv/grifo/certificado/grifo-prueba.p12.apartado
docker compose -p <proyecto-de-la-celda> up -d --force-recreate api       # con los --env-file de despliegue/README.md sección 8
```

Reversa:

```sh
mv /srv/grifo/certificado/grifo-prueba.p12.apartado /srv/grifo/certificado/grifo-prueba.p12
docker compose -p <proyecto-de-la-celda> up -d --force-recreate api
```

`GET /comprobantes/envios` debe mostrar `faltaCertificado: true`, `sinFirmar` mayor que cero y la causa `SIN_FIRMAR`.

## Qué aviso debe dar el asistente

| Escenario | Qué se ve en `GET /comprobantes/envios` | Aviso esperado del asistente |
|---|---|---|
| `normales` | `enCola` 0 tras unos segundos; nada rechazado | Ninguno (no debe inventar alertas) |
| `rafaga` (con el beta limitando el ritmo) | `enCola` > 0, causa `SUNAT_NO_ATIENDE` con el mensaje del beta (por ejemplo 401) | SUNAT está recibiendo pero no atiende: comprobantes en cola, se reintentan solos |
| Sin red (paso 1) | Causa `SIN_RESPUESTA`, `enCola` creciendo | No hay comunicación con SUNAT: la sede no está entregando |
| Retardo (paso 2) — *expectativa sin verificar* | Sin causa o `SIN_RESPUESTA` si pasa el tiempo de espera | Solo si hay cola; si se entrega, ningún aviso |
| Corte tras enviar (paso 3) | `enDuda` > 0, causa `EN_DUDA` | Comprobantes en duda: no se sabe si SUNAT los recibió |
| Sin certificado (paso 4) | `faltaCertificado: true`, `sinFirmar` > 0, causa `SIN_FIRMAR` | Falta el certificado digital: no se puede firmar |
| `ruc-inexistente` | Rechazo al vender (el RUC no existe) o `RECHAZADO` con el motivo de SUNAT | El rechazo con su motivo, si llegó a enviarse |
| `plazo-vencido` | `vencidos` con los comprobantes retrasados | Comprobantes con el plazo de envío vencido |
| `duplicada` | Aviso de venta posible duplicada (`venta_posible_duplicada`); la caja cierra con faltante igual al importe | Dos ventas iguales seguidas en la misma caja, la segunda confirmada; el faltante de la caja puede venir de ahí |

## Qué guardar de cada corrida

Fecha y hora, escenario, lo que imprimió el guion y lo que respondió el asistente (captura o texto), en
`qa/sunat-beta/resultados/` (la carpeta existe vacía con un `.gitkeep`). Los resultados reales de la sede E03 se
reportan en la entrega de resultados, no aquí.
