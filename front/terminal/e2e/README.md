# Pruebas de punta a punta de la terminal (Playwright)

Cubren lo que jsdom + MSW no prueban: cookies reales entre dos puertos, Web Locks, avisos en vivo (SSE) reales y el
flujo con el administrador aprobando. Corren en un Chromium real, **en local** (todavía no en el CI).

## Qué necesitas

1. Una API propia en el **8092** con una base nueva (nunca la API del 8081 ni su base):

   ```bash
   docker exec grifo2_db dropdb -U grifo --if-exists --force grifo_v2_e2e
   docker exec grifo2_db createdb -U grifo grifo_v2_e2e
   cd api && GRIFO_API_PORT=8092 GRIFO_COOKIES_SEGURAS=false \
     GRIFO_DB_URL=jdbc:postgresql://localhost:5433/grifo_v2_e2e ./mvnw -q spring-boot:run
   ```

2. Chromium: `pnpm --filter @grifo/terminal exec playwright install chromium` (una vez).
3. La clave del administrador de esa base en `GRIFO_E2E_ADMIN_CLAVE` (en la base nueva es la de desarrollo, la de
   `grifo.admin.password`); el usuario es `admin` o el de `GRIFO_E2E_ADMIN_USUARIO`. No hay valor por defecto en el código.

## Cómo correrlas (desde `front/`)

```bash
GRIFO_E2E_ADMIN_CLAVE=... pnpm --filter @grifo/terminal e2e
```

Playwright levanta solo tres servidores con `GRIFO_API_URL=http://localhost:8092`: la terminal en **5175**
(canal `terminal`), el panel en **5176** (canal `admin`) y la terminal de producción (`vite build` en `dist-e2e/` y
`vite preview`) en **5177**, la única donde se registra el service worker. No usa 4173, 5173, 5174 ni 8081.

## Qué prueban (`terminal.spec.ts`)

1. Activación: pedir, aprobar el administrador por la API, escribir el código; la cookie `grifo_terminal` es HttpOnly.
2. PIN y aprobación en vivo: espera, aprobación y paso a `/venta` sin recargar; recargar restaura la sesión.
3. Rechazo con motivo: vuelve al PIN mostrándolo.
4. Cookies por canal: panel y terminal en el mismo navegador; salir o renovar en uno no toca al otro.
5. Capturas (1280×800 y 800×1280) en `e2e/capturas/` (fuera de git) y áreas táctiles de al menos 44 × 44 px.
7. Venta (parte 3b): abre caja y vende S/ 50 en efectivo con boleta (aparece en «Últimas ventas del turno»).
8. Vende `5.000` galones con tarjeta: el botón muestra el total de la cotización y la venta lo cobra.
9. Factura a crédito con placa y kilometraje.
10. Red cortada: `page.route` deja llegar la primera `POST /ventas` al servidor y corta su respuesta; la venta queda «por
    confirmar», el reintento usa el mismo uuid y la API (`GET /ventas?cajaId=`) cuenta una sola venta.
11. Capturas de la venta (formulario lleno, por confirmar, registrada) y teclas de al menos 44 × 44 px.

Antes de las pruebas de venta, `prepararVenta()` (en `apoyo.ts`) deja por la API, sin repetir lo que ya existe, un
combustible «Regular» a S/ 20.90 con su tanque y una manguera en la isla de la terminal, y un cliente con RUC, línea
activa y una unidad con placa.

`apoyo.ts` habla con la API como administrador (crea trabajador, cuenta y PIN, aprueba y rechaza); los datos llevan un
sufijo aleatorio, así que se puede repetir la corrida. Al terminar cada prueba se cierran las sesiones que quedaron
abiertas para liberar la terminal.

12. Diseño de la venta: en 1280×800 la columna de venta cabe sin desplazar la página (de «01 · Combustible» a «Generar
    venta», también con crédito) y, con la venta por confirmar o sin conexión, el aviso y el botón siguen a la vista; en
    800×1280 el botón y el aviso siguen a la vista. Cuando la respuesta se pierde, la prueba también corta la lista de
    ventas (como una red caída de verdad); si no, la terminal ve la venta en la lista y la resuelve sola.

## Parte 3c (jornada, caja, avisos en vivo y aplicación guardada)

13. Jornada: el contador de la cabecera corre; «Entregar caja» con el efectivo declarado (`100,5` → `S/ 100.50`) muestra
    «Caja #N entregada · declaraste S/ …» y pide abrir otra caja (sin resumen de la anterior).
14. «Cerrar turno» con una caja abierta lo advierte y deja «Entregar caja» primero; al cerrar, el ingreso dice «Turno
    cerrado: trabajaste H h M min».
15. El administrador cambia el precio (`PUT /productos/{id}/precio`): la terminal muestra «Nuevo precio de Regular: S/
    21.50» sin recargar, vuelve a cotizar (4.651 gal) y la venta cobra con el precio nuevo (lo cuenta la API). Al terminar
    devuelve el precio a S/ 20.90.
16. El administrador bloquea y desbloquea la estación (`POST /estaciones/1/bloqueo`): el formulario se deshabilita al
    instante y vuelve sin perder el monto ni el combustible.
17. Con el service worker (build de producción en el 5177): tras una visita, recargar con `context.setOffline(true)`
    abre la terminal con «Sin conexión…»; el caché guarda `/index.html` y `/assets/`, nunca `/api/`.
18. Capturas 1280×800 y 800×1280 de la venta con la columna lateral completa (actividad de la isla, últimas ventas y
    resumen de caja) y de los diálogos de entrega y de cerrar turno; en 1280×800 ni la página ni la columna se desplazan.
19. Con crédito y el aviso «Sin conexión» a la vista, la placa y el kilometraje no quedan bajo el botón fijo ni bajo el
    aviso.
20. Recargar sin red con la sesión abierta (build de producción en el 5177): la terminal dice «Sin conexión; recuperando tu
    sesión…» (no pide el PIN) y, al volver la red, sigue en la venta sin teclear nada.
