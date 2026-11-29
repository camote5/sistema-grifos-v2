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
  `SIN_FIRMAR`. Detalle en docs/v2/backend.md 4.4 y en `despliegue/README.md` (sección 9, cuando esté en tu rama; en esta aún no existe).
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
| `duplicada` | Venta en efectivo de `--importe` (20.00) y enseguida otra igual: comprueba el 409 `VENTA_PARECIDA`, la reenvía con `confirmaParecida: true` y el mismo uuid, y cierra la caja declarando el efectivo sin contar la segunda venta (faltante = importe). `--sin-cerrar` deja la caja abierta; `--sin-confirmar-en-terminal` salta la comprobación del 409 (para una API anterior a esta rama). Conviene un `--operador` sin caja abierta, para que la caja sea recién abierta: si ya tenía una, el guion lo avisa y sigue en ella. |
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
por fuera de plazo. Para volver atrás: sumar los 8 días con el mismo `UPDATE` (signo contrario) a esas mismas filas.

## Pasos manuales de red y de certificado

Se hacen **dentro de la máquina de la sede de pruebas** (con `sudo`) y siempre se deshacen al terminar. Antes de
cada uno anota la hora: sirve para cruzarla con lo que diga el asistente. Después de deshacerlo, la cola se entrega
sola en el siguiente ciclo del emisor (o con `POST /comprobantes/{id}/reintentar`).

Dos formas de cortar la red. **Prefiere la 1B o la 1C**: la 1A corta TODO el tráfico de la máquina.

### 1. Sin salida a internet (esperado: `SIN_RESPUESTA`)

**1A. Toda la máquina con `tc` (peligroso).** Halla la interfaz de salida con `ip route get 1.1.1.1` (el nombre
que sigue a `dev`, por ejemplo `enp1s0`).

```sh
sudo tc qdisc add dev <interfaz> root netem loss 100%     # cortar
sudo tc qdisc del dev <interfaz> root                     # restaurar
```

Advertencia: esto descarta **todo** el tráfico que sale de esa interfaz, incluida tu sesión SSH si entra por ella: te
quedas sin acceso y no puedes ejecutar la reversa. Úsalo solo con consola local, o programa la reversa antes de
cortar: `sudo sh -c 'sleep 120; tc qdisc del dev <interfaz> root' &`.

**1B. Solo el contenedor de la API (recomendada).** El corte vive en el espacio de red del contenedor: el host y el
SSH no se tocan. El nombre del contenedor sale de `docker ps` (por ejemplo `grifo_e03_api`).

```sh
PID=$(docker inspect -f '{{.State.Pid}}' grifo_e03_api)
sudo nsenter -t $PID -n ip route get 1.1.1.1              # muestra "dev ethN": la interfaz hacia internet
sudo nsenter -t $PID -n tc qdisc add dev <ethN> root netem loss 100%      # cortar
sudo nsenter -t $PID -n tc qdisc del dev <ethN> root                      # restaurar
```

Si cambias el contenedor (recrearlo), el `PID` y el corte se pierden: repite el paso.

**1C. Solo el host de SUNAT, con `iptables` (también segura).** Bloquea lo que los contenedores envían al beta, en la
cadena `DOCKER-USER`; el resto del tráfico, del host y de los contenedores, sigue igual.

```sh
getent ahostsv4 e-beta.sunat.gob.pe | awk '{print $1}' | sort -u > /tmp/ips-beta-sunat.txt
for ip in $(cat /tmp/ips-beta-sunat.txt); do sudo iptables -I DOCKER-USER -d $ip -p tcp --dport 443 -j DROP; done   # cortar
for ip in $(cat /tmp/ips-beta-sunat.txt); do sudo iptables -D DOCKER-USER -d $ip -p tcp --dport 443 -j DROP; done   # restaurar
```

La lista de IP se guarda para que la reversa borre exactamente lo que se puso aunque el DNS cambie. Con `DROP` la
conexión se queda esperando hasta el tiempo de espera de la API (es lo que produce `SIN_RESPUESTA`).

Con cualquiera de las tres: haz ventas (`normales`: quedarán `PENDIENTE`), espera un ciclo del emisor y mira
`GET /comprobantes/envios`: `causas` con `SIN_RESPUESTA`. Restaura y comprueba que se entregan.

### 2. Retardo de 3 segundos

Misma mecánica que arriba, con el retardo en lugar de la pérdida. Con `tc` en el host (afecta también al SSH, que se
vuelve lento pero no se corta) o, mejor, dentro del contenedor:

```sh
sudo tc qdisc add dev <interfaz> root netem delay 3000ms     # en el host
sudo tc qdisc del dev <interfaz> root
sudo nsenter -t $PID -n tc qdisc add dev <ethN> root netem delay 3000ms   # solo el contenedor (recomendado)
sudo nsenter -t $PID -n tc qdisc del dev <ethN> root
```

Con la API y los tiempos configurados (`grifo.sunat.tiempo-respuesta`, 20 s por defecto) el envío tarda, pero se
completa; es útil para ver cuánto tarda una venta en confirmarse y que la venta nunca espera a SUNAT.

### 3. Corte justo después de enviar (esperado: en duda)

Se busca que SUNAT reciba el comprobante pero la API no vea la respuesta, para que quede `en_duda_desde` y se cuente
en `enDuda` (docs/v2/backend.md 4.4). Cómo intentarlo: lanza una venta y, apenas la API la registra, corta con 1B o
1C (en ese orden y sin esperar el ciclo de reintento); restaura a los pocos segundos. Hazlo varias veces: la ventana
es de milisegundos. **Puede no reproducirse en el beta**: sin servicio de consulta de CDR (`GRIFO_SUNAT_URL_CONSULTA`
vacío en el beta) la API no confirma el resultado, pero el beta responde tan rápido que casi siempre la respuesta
llega antes del corte. Si no ocurre, la cobertura de este caso queda en las pruebas automáticas de la API.

### 4. Sin certificado (esperado: `SIN_FIRMAR`)

Sin el `.p12` la API arranca y vende, pero no firma: los comprobantes quedan en cola. El certificado lo indica
`GRIFO_SUNAT_CERTIFICADO` (ruta dentro del contenedor, montada desde el equipo). Ubica el archivo en el equipo y
renómbralo; luego **recrea** el contenedor de la API (reiniciar no basta si el archivo se monta al crearlo):

```sh
mv <ruta>/certificado.p12 <ruta>/certificado.p12.apartado
docker compose -p <proyecto-de-la-celda> up -d --force-recreate api       # desde la carpeta del despliegue de la celda
```

Reversa:

```sh
mv <ruta>/certificado.p12.apartado <ruta>/certificado.p12
docker compose -p <proyecto-de-la-celda> up -d --force-recreate api
```

`GET /comprobantes/envios` debe mostrar `faltaCertificado: true`, `sinFirmar` mayor que cero y la causa `SIN_FIRMAR`.

## Qué aviso debe dar el asistente

| Escenario | Qué se ve en `GET /comprobantes/envios` | Aviso esperado del asistente |
|---|---|---|
| `normales` | `enCola` 0 tras unos segundos; nada rechazado | Ninguno (no debe inventar alertas) |
| `rafaga` (con el beta limitando el ritmo) | `enCola` > 0, causa `SUNAT_NO_ATIENDE` con el mensaje del beta (por ejemplo 401) | SUNAT está recibiendo pero no atiende: comprobantes en cola, se reintentan solos |
| Sin red (paso 1) | Causa `SIN_RESPUESTA`, `enCola` creciendo | No hay comunicación con SUNAT: la sede no está entregando |
| Retardo (paso 2) | Sin causa o `SIN_RESPUESTA` si pasa el tiempo de espera | Solo si hay cola; si se entrega, ningún aviso |
| Corte tras enviar (paso 3) | `enDuda` > 0, causa `EN_DUDA` | Comprobantes en duda: no se sabe si SUNAT los recibió |
| Sin certificado (paso 4) | `faltaCertificado: true`, `sinFirmar` > 0, causa `SIN_FIRMAR` | Falta el certificado digital: no se puede firmar |
| `ruc-inexistente` | Rechazo al vender (el RUC no existe) o `RECHAZADO` con el motivo de SUNAT | El rechazo con su motivo, si llegó a enviarse |
| `plazo-vencido` | `vencidos` con los comprobantes retrasados | Comprobantes con el plazo de envío vencido |
| `duplicada` | Aviso de venta posible duplicada (`venta_posible_duplicada`); la caja cierra con faltante igual al importe | Dos ventas iguales seguidas en la misma caja, la segunda confirmada; el faltante de la caja puede venir de ahí |

## Qué guardar de cada corrida

Fecha y hora, escenario, lo que imprimió el guion y lo que respondió el asistente (captura o texto), en
`qa/sunat-beta/resultados/` (la carpeta existe vacía con un `.gitkeep`). Los resultados reales de la sede E03 se
reportan en la entrega de resultados, no aquí.
