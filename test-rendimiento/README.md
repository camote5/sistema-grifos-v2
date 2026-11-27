# Pruebas de rendimiento

Carga realista y fallos provocados sobre el sistema desplegado (una celda por sede y el centro), entrando por **la
entrada de cada sede** (su gateway), como en producción. Resultados: [`resultados/`](resultados/).

## Qué hay

| Archivo | Para qué |
|---|---|
| `banco_de_carga.py` | Deja una sede lista: islas, terminales y operadores de carga, mangueras, clientes y stock |
| `comun.py` | Lo que hace un operador al empezar su turno: PIN en su terminal, aprobación del administrador y caja |
| `locustfile.py` | La carga mixta de un día pesado (Locust) |
| `rafaga.py` | N ventas del mismo combustible lanzadas en el mismo instante |
| `auditoria.sh` | Comprueba el cuadre directo en las bases después de una prueba |
| `reset-demo.sh` | Devuelve las sedes de prueba a su banco limpio |
| `correr.sh`, `entorno.sh`, `resumen.py` | Correr dentro del contenedor de Locust, variables de la demo y tabla de una corrida |

`.estado/` (credenciales de carga) y `salidas/` (salidas crudas) no se suben al repositorio.

## Cómo se corre (demo en máquinas virtuales)

```bash
source entorno.sh
# 1. Una vez por sede: el banco de carga (no vende nada; se puede repetir)
GRIFO_SEMILLA_ADMIN_CLAVE=… python3 banco_de_carga.py --api http://10.10.50.11:8088 --usuario <admin> \
    --operadores 20 --estado .estado/e01.json
# 2. Carga mixta: 40 operadores (20 por sede) + ruido, 5 minutos → salidas/referencia*
./correr.sh locust referencia 44 44 300s
python3 resumen.py referencia
# 3. Ráfaga: 20 ventas en el mismo instante en E01
./correr.sh python rafaga.py e01 20
# 4. Cuadre
./auditoria.sh
# 5. Volver al banco limpio (BORRA lo que vendieron las pruebas)
./reset-demo.sh
```

## La carga mixta

| Quién | Peso | Qué hace |
|---|---|---|
| Operador | 9 | Empieza su turno y luego, con pausas de 2 a 8 s: 70 % cotiza y vende; 15 % tres ventas a la vez; 5 % reenvía la misma venta dos veces a la vez (debe ser una); 10 % mira su caja |
| Ruido | 1 | El administrador pide reportes (API y analítica), stock y monitoreo mientras se vende |

Cada sede tiene 20 puestos (operador + terminal). Con más usuarios virtuales que puestos, los que sobran comparten
puesto: es más carga de la que una sede real puede generar.

## Cuidados

- **Las corridas toman el candado del autodespliegue**: si entra un cambio a `develop` durante una prueba, el
  despliegue espera a que termine (un despliegue a mitad de una corrida la invalida).
- **Las peticiones llevan el nombre del dominio** (`DOMINIO`), como llegan en producción.
- **No se prueba contra el enlace público de Tailscale**: es un servicio de terceros. Todo lo propio (gateway,
  límites, API, base) sí está en la ruta.
- **Todo corre en un solo equipo**: el generador de carga compite por CPU con las máquinas. Las latencias son un
  piso pesimista, no una cifra de producción.
- **SUNAT va simulado.**

## Lo que el sistema hace distinto de un plan genérico

- La venta se identifica por un `uuid` en el cuerpo (no hay cabecera `Idempotency-Key`).
- La venta cobra el precio vigente **en ese instante**; la terminal no envía precio, así que no existe un «409 por
  precio desfasado». Se comprueba que ninguna venta use un precio que no era el vigente.
- El stock no es una columna: es recepciones menos despachos.
- Un tanque admite 12 ramales como mucho: las islas de carga usan un segundo tanque por combustible (`…-C`).
