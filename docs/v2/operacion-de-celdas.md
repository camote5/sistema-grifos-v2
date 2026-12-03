# Operación de las celdas y del centro

**Fecha:** 26/11/26

Cómo se despliega, se respalda, se vigila y se amplía el sistema desde que cada sede es una **celda** (su API, su base
y sus fronts) y lo común vive en el **centro**. El porqué de cada pieza está en `docs/v2/backend.md`, secciones 4.19 a
4.23; aquí está el cómo. Los nombres de archivos y scripts son los de la demo (`/proyectos/despliegue`, fuera de este
repositorio); en otra instalación cambian los nombres, no los pasos.

## 1. Qué corre y dónde

| Instalación | Servicios | Base | Quién la usa |
|---|---|---|---|
| **Centro** | `ms-central`, `ms-precios`, analítica y asistente del dueño, gateway | `grifo_central`, `grifo_precios` | El dueño, desde su app |
| **Celda** (una por sede) | API, analítica y asistente de la sede, gateway con el panel y la terminal | La de la sede | El administrador y los operadores de esa sede |

Reglas que no se rompen:

- **Cada sede vende sola.** Nada de lo que hace una terminal espera al centro ni a otra sede.
- **Cada celda tiene sus propios secretos:** contraseña de base, llave de firma de tokens, URL secreta del
  administrador y clave ante el centro. Ninguno se comparte entre sedes.
- **La celda empieza la conversación** con el centro (latido, envío de eventos, consulta de precios). El centro solo
  llama a una celda cuando el dueño pide ver o hacer algo en ella, y con el token del dueño.
- **Cada servicio escribe solo en su base.**

## 2. Sumar una sede

1. **Registrarla en `ms-central`** (`POST /api/v1/sedes` como dueño). El centro le asigna su **número de serie** de
   comprobantes (`F00n`, `B00n`, `FC0n`, `BC0n`) y entrega la **clave de la celda una sola vez**.
2. **Registrarla en `ms-precios`** (`POST /api/v1/sedes` con su planta), para que le calcule y publique precios.
3. **Crear su configuración** con secretos nuevos: `GRIFO_SEDE_CODIGO`, `GRIFO_SEDE_SERIE` (el número que dio el
   centro), nombre, dirección, anexo SUNAT, `GRIFO_CELDA_CLAVE`, `GRIFO_CENTRAL_URL`, `GRIFO_PRECIOS_URL`, y sufijo de
   cookies si comparte nombre de host con otra celda.
4. **Decirle al centro cómo llegar a ella:** su URL en `GRIFO_API_URL` de `ms-precios` (para avisarle de precios) y en
   `GRIFO_CENTRAL_CELDAS` de `ms-central` e `IA_SEDES` del asistente (para la app del dueño).
5. **Levantarla.** Al arrancar con una base nueva adopta su código, su nombre y sus series (4.19). Crear su usuario de
   analítica (hereda `grifo_analitica`).
6. **Cargar sus datos** (islas, tanques, personal): a mano desde su panel o con `datos/semillas/banco_de_celda.py`.

En la demo, los pasos 1 a 5 son un comando: `scripts/alta-de-sede.sh <código> "<nombre>" <puerto> <usuario-admin>`.
Se puede repetir si algo falla a medias: no rehace lo ya hecho. Probado el 26/11/26 con una tercera sede: 23 segundos
hasta tenerla en línea en el centro, con sus series F003/B003 y su administrador propio.

**Cuidados.** El número de serie no se cambia después de que la sede emitió un comprobante. El código de la sede debe
ser el mismo en `ms-central`, en `ms-precios` y en `GRIFO_SEDE_CODIGO`.

## 3. Retirar una sede

1. Dar de baja la sede en `ms-central` (`PUT /api/v1/sedes/<código>` con `{"activa": false}`) y en `ms-precios`. Deja
   de latir y de recibir órdenes; su historia sigue en el consolidado y el dueño la puede consultar.
2. Quitar su URL de `GRIFO_API_URL`, `GRIFO_CENTRAL_CELDAS` e `IA_SEDES` y reiniciar esos servicios. Si no se quita de
   `GRIFO_API_URL`, la bandeja de avisos de `ms-precios` nunca se vacía.
3. Detener la celda. **Su base no se borra** sin un respaldo verificado: ahí están sus comprobantes.

## 4. Actualizar

- **Primero el centro, después las celdas, una por una.** Los contratos (latido, eventos, precios) llevan versión y
  solo crecen: el centro entiende a una celda de la versión anterior, y lo que no conoce de una más nueva lo ignora.
- Antes de actualizar: respaldo de todas las bases. Si la versión nueva no arranca sana, se vuelve a la imagen
  anterior. En la demo lo hace `scripts/autodesplegar.sh` (respalda, construye, levanta, comprueba y revierte).
- **La demo se actualiza sola con lo que llega a `develop`**, venga de la computadora que venga: cada minuto compara
  el último commit de GitHub con el desplegado. Construye con los `Dockerfile` del repositorio
  (`despliegue/imagenes/`); hasta el 27/11/26 usaba copias propias, y una desactualizada (le faltaba `pronostico/`
  en la analítica) hizo fallar dos despliegues, que se revirtieron solos. Lo que **no** viaja con el repositorio:
  los `compose` de cada máquina, las variables de `.env` y la configuración de nginx; un cambio ahí se aplica a mano.
- Si un despliegue falla, `logs/autodespliegue.log` dice qué servicio no quedó sano. Ese commit no se reintenta: se
  espera al siguiente, o se fuerza con `scripts/autodesplegar.sh --forzar`.
- Una migración de una celda corre al arrancar su API; mientras tanto esa sede no atiende (segundos). Las demás no se
  enteran.

## 5. Respaldos

| Qué | Dónde está | Si se pierde |
|---|---|---|
| Base de cada celda | En la celda | Se pierden las ventas y comprobantes de esa sede: **es el respaldo que importa** |
| `grifo_central` | En el centro | El registro de sedes, la cuenta del dueño y las órdenes. El consolidado se reconstruye solo: basta vaciar `sincronizacion_central.carga_inicial_en` en cada celda |
| `grifo_precios` | En el centro | Parámetros y precios publicados; las celdas siguen vendiendo con su copia |
| Archivos de variables | Fuera del repositorio, permiso 600 | Sin la llave de firma de una celda, sus sesiones se cierran; sin el certificado SUNAT, no emite |

En la demo, `scripts/respaldo.sh` genera un archivo cifrado por base (cada celda, `grifo_central` y `grifo_precios`).
Un respaldo vale cuando se probó restaurarlo.

**Restaurar el centro** no desordena las órdenes: cada celda recuerda las que ya ejecutó y, si el centro reutiliza un
número para una orden distinta, la trata como nueva (4.21).

## 6. Vigilar

Lo que el dueño ve por sede en `GET /api/v1/sedes` de `ms-central`:

| Alerta | Qué significa | Qué hacer |
|---|---|---|
| `SIN_CONEXION` | Sin latido en 90 s | Revisar el internet o la API de la sede. **La sede sigue vendiendo** si solo cayó el enlace |
| `SINCRONIZACION_ATRASADA` | Tiene eventos por enviar y el centro no recibe un lote hace 10 min | Revisar el log de la API de la sede (`EnvioAlCentro`) y `evento_salida.error` |
| `BLOQUEO_SIN_APLICAR` | La sede no está como el dueño la dejó | La orden aún no llegó a la sede (desde el 03/12/26 el administrador ya no bloquea ni desbloquea) |
| `SERIE_DISTINTA` | La celda usa otro número de serie que el asignado | Corregir la configuración **antes** de que emita |

En cada celda: `SELECT count(*) FROM evento_salida WHERE enviado_en IS NULL` (lo que falta enviar) y
`… WHERE error IS NOT NULL` (filas que el centro rechazó: se revisan a mano).

En la demo, `scripts/estado.sh` muestra contenedores, sedes y enlaces, y sale con 1 si algo está mal.

**Cortacircuitos** (docs/v2/backend.md 4.25). Desde la red privada, la salud de `ms-central` dice a qué sedes dejó de
llamar, y la de cada sede, si dejó de consultar DNI y RUC:

```bash
curl -s http://10.10.50.31:8083/actuator/health | jq '.components.circuitBreakers.details | map_values(.details.state)'   # ms-central en app-a
curl -s http://10.10.50.11:8081/actuator/health | jq '.components.circuitBreakers.details | map_values(.details.state)'   # API de sede-e01
```

`CLOSED` es lo normal; `OPEN` significa que ese destino falló y no se le llama por 30 s; `HALF_OPEN`, que se está
probando si ya volvió. Un cortacircuito aparece la primera vez que se usa. `app-a` y `app-b` llevan cada una los suyos.
En el log: `docker logs <contenedor> 2>&1 | grep Cortacircuito`.

## 7. Qué pasa cuando algo cae

Comprobado en la demo el 26/11/26, salvo donde se indica.

| Falla | La sede | El dueño | Al volver |
|---|---|---|---|
| Cae el centro (o el internet de la sede) | Vende, emite y cierra cajas normal. Guarda lo pendiente en su bandeja | Ve la sede «sin conexión desde las HH:MM» con lo último que sincronizó | Se pone al día sola: 12 ventas hechas con el centro caído llegaron en ~25 s, con los totales idénticos |
| Cae `ms-precios` | Vende con el último precio | No puede cambiar precios | La sede recibe los precios nuevos en su siguiente consulta (30 s) |
| Cae una celda | Esa sede no vende | Las demás no se enteran; el centro avisa | Arranca y sigue |
| El centro rechaza una fila | Sigue enviando las demás | — | La fila queda apartada con su motivo (`evento_salida.error`) |
| Se pierde la confirmación de una orden | No la ejecuta dos veces | La ve pendiente hasta el siguiente latido | Se confirma sola |
| Reinicio de la celda con el centro caído | Vende normal | Su token da 401 en esa sede hasta que el centro vuelva | *(solo con pruebas automáticas)* |
| SUNAT o el PSE caídos | Los comprobantes quedan en cola (4.5) | — | Se envían solos |

Desde el 28/11/26 la consulta del dueño a cada sede pasa por un cortacircuito (docs/v2/backend.md 4.25): tras 5
fallas seguidas el centro deja de llamar a la sede caída por 30 s y la muestra «sin conexión» en el acto.

**Mostrarlo** (probado en la demo el 28/11/26 con la sede vacía, `sede-e03`): congelar su API con
`docker pause grifo_e03_api` y pedir el resumen del dueño varias veces. Las primeras consultas tardaron 4 s cada una
(6 en la prueba, repartidas entre `app-a` y `app-b`, que llevan cada una su cortacircuito) y las siguientes 0,07 s, con
la sede «Sin conexión…» y `sede-E03` en `OPEN` en la salud de las dos, que siguió `UP`. Tras `docker unpause`, a los 30 s
el cortacircuito pasó a medio abierto y se cerró solo con las consultas siguientes; la sede volvió a verse con conexión
unos 25 s después de reactivarla. Mientras está abierto, `ms-central` ya no repite «La sede E03 no respondió al
monitoreo» por cada consulta: queda la línea de cuando se abrió y la de cuando se cerró.

## 8. Claves

- **Clave de una celda:** se renueva con `POST /api/v1/sedes/<código>/clave`; la anterior deja de servir en el acto.
  Poner la nueva en `GRIFO_CELDA_CLAVE` y reiniciar la API de esa sede. Mientras tanto la sede vende y acumula.
- **Contraseña del dueño:** `POST /api/v1/auth/clave` en `ms-central`. Cinco intentos fallidos hacen esperar 15 min.
- **Si roban o se pierde el equipo de una sede:** renovar su clave de celda (corta su acceso al centro), darla de baja,
  revocar su certificado SUNAT. Las demás sedes no comparten nada con ella.
- **Tráfico celda ↔ centro:** cifrado (HTTPS o red privada). Por ahí viajan la clave de la celda y el token del dueño.

## 9. Pendiente

- Una clave por celda ante `ms-precios` (hoy es una para todas).
- Enviar al centro recepciones, mediciones y saldos de crédito (hoy llega el stock ya calculado).
- Alta disponibilidad del centro (fase 8): el centro es lo único compartido; cada celda ya es autónoma.
