# Crédito: el contado es una venta normal, y los 13 pendientes de la línea de crédito

**Fecha:** 07/11/26

## Intención

Una empresa con línea de crédito que paga al contado es un cliente más: se emite la venta del
momento y nada más. Su deuda, su línea suspendida o deshabilitada, o que no tenga placas
registradas son asuntos internos de la empresa y no deben frenar el flujo de venta normal. De paso
se cierran los 13 errores menores que dejó la revisión de la rama de crédito
(`docs/reportes/2026-11-06-pendientes-lineas-de-credito.md`), que el usuario quiere resolver ya.

## Reglas nuevas (decididas por el usuario el 07/11/26)

1. **Contado = venta normal.** Con el RUC de una empresa con línea y pago al contado (efectivo,
   tarjeta o billetera), la venta se valida como la de cualquier cliente: no se exige placa ni
   kilometraje, y el estado de la línea o la deuda no importan. Reemplaza la regla 2b de
   `docs/v2/backend.md` 4.15 ("placa y km con cualquier medio de pago") y cierra R1 y R2 del
   reporte: ya no aplican.
2. **El crédito no se mezcla.** Una venta con pago `CREDITO` lleva un solo pago, por el total. Un
   pago a crédito junto con otro medio se rechaza: «Una venta a crédito se paga entera a crédito».
3. **A crédito, sin cambios:** factura, línea activa, placa del padrón, kilometraje, combustibles
   permitidos, topes por carga y por día y disponible. Como ya no hay parte al contado, los topes y
   el disponible se miden sobre el total.

## Decisiones de Claude (el usuario puede corregirlas)

- **Placa y km al contado:** la terminal no muestra esos campos al contado y la API los rechaza si
  llegan, como hoy con un cliente sin línea («La placa y el kilometraje solo van con una venta a
  crédito»). Así no hay dos comportamientos según quién sea el cliente.
- **Aviso en la terminal:** si la línea no está activa se sigue mostrando «Línea … Solo al
  contado.», pero ya no bloquea Generar. El aviso «sin placas autorizadas» solo aparece si se
  elige Crédito.
- **Ventas mixtas a crédito ya registradas:** quedan como están; la regla vale desde el despliegue.
  No se migra nada.

## Los 13 pendientes

Cada uno se corrige como dice «Lo esperado» en el reporte, con una prueba que falla primero. Lo que
el reporte deja abierto, se fija aquí:

| # | Corrección | Nota |
| --- | --- | --- |
| 1 | `anularConsumo`: si el mes de la venta no tiene movimientos, baja del saldo inicial | |
| 2 | `creditoDisponible` con `.max(0)` | |
| 3 | Sin motivo, el aviso termina sin «: null» | |
| 4 | `ContentDisposition` con UTF-8 | |
| 5 | Manejador de `MaxUploadSizeExceededException` en español (413) y prueba con servidor real | |
| 6 | Columna `cantidad` y `unidad` en `resumen.csv` | |
| 7 | Validar `mes`, capturar `ErrorApi`, `urlencode`, `int()` protegido en el panel | |
| 8 | Índice `venta (unidad_id, fecha_hora)` en **V21**; `periodos` suma los meses en la base (una consulta agregada) en vez de recorrer el historial | Migración nueva |
| 9 | `registrarDevolucion` carga con `PESSIMISTIC_WRITE` | |
| 10 | Estado de cuenta: «Pagos del mes» muestra lo aplicado a ese mes y el total como dato secundario | |
| 11 | `flotaCompleta` y `armar` usan la misma condición (ahora: solo con Crédito) | Sale solo con la regla 1 |
| 12 | Tres filas OPERADOR → 403 en `PermisosPorRolTest` | |
| 13 | Botón desactivado al enviar y `uuid` por formulario en `POST /clientes/{id}/pagos` | Ver abajo |

**13, idempotencia del pago:** el panel genera un `uuid` al pintar el formulario y lo manda con el
pago. La API guarda el `uuid` (columna única en `pago_cliente`, en V21) y, si llega otra vez, responde
el pago ya registrado sin crear otro. Es la misma técnica que ya usan las ventas.

Las dos observaciones del revisor (defensa en `registrarPago` y la re-suspensión al anular un pago)
y E1 (reloj de Docker en la Mac) quedan fuera.

## Enfoques considerados

1. **Una rama y un PR, un commit por punto** (`api/v2-credito-contado-y-pendientes`). **Elegido por
   el usuario.** Una sola revisión; la regla y el error 11 van juntos porque tocan el mismo código.
2. Dos PRs (regla, luego los 13): revisión más limpia, pero el segundo depende del primero.
3. Un PR por punto: 14 PRs encadenados sobre los mismos archivos, con conflictos casi seguros.

## Restricciones

- Lógica de negocio solo en `api/`; el panel y la terminal solo reflejan la regla.
- Las migraciones aplicadas no se tocan: todo lo de datos va en V21.
- Pruebas contra la base temporal `grifo_v2_pruebas`, nunca contra la de desarrollo.
- `docs/v2/backend.md` 4.15 y el reporte de pendientes se actualizan en la misma rama: la regla
  nueva, y el seguimiento de cada punto como cerrado.
- Nada de merge ni push a `develop` o `main`: se entrega como PR.

## Lo que queda al constructor

El orden de los commits, los nombres de las pruebas y la forma exacta de los mensajes, siguiendo el
estilo de `api/` y `web/`.
