# Avisos con destino: del mensaje de PetroIA a la sección del problema

Fecha: 2026-12-02 · Componentes: `ia/`, `front/panel/`, `front/compartido/` · Estado: aprobado («prepara el diseño e impleméntalo»)

## Por qué

PetroIA avisa («La caja de Rosa cerró con S/ 20.00 de menos»), pero para actuar hay que buscar la sección en el menú.
Cada aviso debe llevar a un clic al lugar del panel donde se resuelve.

## Qué se hace

- Cada novedad y cada aviso por iniciativa llevan un campo nuevo, **`destino`**: el nombre de una sección del panel.
  Lo decide el código a partir del tipo; el modelo no interviene.
- El panel pinta bajo el mensaje un enlace «Ir a <sección>» (al lado del botón de seguimiento que ya existe). Vale en
  la pantalla del chat y en la burbuja, y también para los mensajes guardados en el historial desde este cambio.

| Tipo | `destino` | En el panel |
|---|---|---|
| `caja_con_faltante`, hallazgos `caja_*` | `cajas` | Turnos y cajas |
| `comprobante_rechazado`, `sunat_*`, `venta_posible_duplicada` | `comprobantes` | Comprobantes |
| `tanque_sin_stock`, `merma_tanque` | `tanques` | Tanques |
| `precio_cambiado`, `precio_irregular` | `combustibles` | Combustibles |
| `estacion_bloqueada`, `estacion_desbloqueada` | `estaciones` | Estaciones |
| `ingreso_pendiente` | `solicitudes` | Solicitudes de ingreso |
| `asistencia_*`, varios puntos de una persona | `personal` | Personal |

## Decisiones

- **El asistente dice la sección, no la URL.** Las rutas son del panel; la app del dueño podrá usar el mismo campo con
  sus propias pantallas. Una sección que el panel no conoce no pinta enlace.
- **A la sección, no al registro.** Las novedades no traen el identificador de la caja o del tanque; llegar al
  registro exacto pide cambiar la API de la sede y queda fuera.
- **Todo el aviso se puede tocar.** Un clic o un toque en cualquier parte del aviso lleva a su sección, igual que el
  enlace (que queda para el teclado y los lectores de pantalla). Un botón de dentro hace lo suyo, y quien selecciona
  el texto para copiarlo no sale del chat.
- El resumen «Y N novedades más» no lleva destino: junta tipos distintos.
- Los mensajes guardados antes de este cambio no tienen `destino` y se ven como hoy.
- Sin CSS nuevo: el enlace usa las clases de botón que el panel ya tiene.

## Fuera de alcance

La app Android, el filtro dentro de la sección (por ejemplo, solo rechazados) y el tutorial guiado, que reutilizará
este mismo campo.

## Pruebas

- `ia/`: cada tipo de novedad y de aviso sale con su destino; el resumen, sin él; queda guardado en el historial.
- Panel: un aviso con destino muestra el enlace a la ruta correcta; sin destino o con uno desconocido, no hay enlace.
