import { expect, test } from '@playwright/test';
import type { BrowserContext, Page } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  ADMIN_USUARIO,
  bloquearEstacion,
  cambiarPrecioDelCombustible,
  PANEL_URL,
  activarEquipo,
  adminClave,
  aprobarActivacion,
  aprobarIngreso,
  crearOperador,
  liberarTerminal,
  prepararVenta,
  rechazarIngreso,
  sufijo,
  ventasDeCaja,
} from './apoyo';
import type { DatosDeVenta, Operador } from './apoyo';

const CAPTURAS = resolve(dirname(fileURLToPath(import.meta.url)), 'capturas');

/** Elige al operador y escribe su PIN con el teclado en pantalla. */
async function escribirPin(pagina: Page, operador: Operador, pin = operador.pin) {
  await pagina.getByRole('button', { name: operador.nombre }).click();
  for (const digito of pin) await pagina.getByRole('button', { name: digito, exact: true }).click();
}

const operadoresCreados: number[] = [];
async function nuevoOperador(): Promise<Operador> {
  const operador = await crearOperador();
  operadoresCreados.push(operador.usuarioId);
  return operador;
}

// La terminal de la isla 1 es una sola: tras cada prueba se cierran las sesiones que quedaron abiertas.
test.afterEach(async () => {
  await liberarTerminal(...operadoresCreados.splice(0));
});

test('1. activación: pedir, aprobar el administrador, escribir el código y llegar al ingreso con la cookie del equipo', async ({ page, context }) => {
  await page.goto('/');
  await expect(page).toHaveURL(/\/activar$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Activar este equipo' })).toBeVisible();

  const referencia = `Tablet e2e ${sufijo()}`;
  await page.getByLabel('Referencia del equipo').fill(referencia);
  await page.getByRole('button', { name: 'Pedir activación' }).click();
  await expect(page.getByText(/^Solicitud N\.º \d+$/)).toBeVisible();
  await expect(page).toHaveURL(/\/activar\?solicitud=\d+/);

  const codigo = await aprobarActivacion(referencia);
  await page.getByLabel('Código de activación').fill(codigo);
  await page.getByRole('button', { name: 'Activar' }).click();

  await expect(page.getByRole('heading', { level: 1, name: /^Terminal \S+/ })).toBeVisible();
  await expect(page.getByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeVisible();
  const cookie = (await context.cookies()).find((c) => c.name === 'grifo_terminal');
  expect(cookie, 'la cookie grifo_terminal existe').toBeDefined();
  expect(cookie?.httpOnly, 'es HttpOnly: el JavaScript no la ve').toBe(true);
  expect(await page.evaluate(() => document.cookie)).not.toContain('grifo_terminal');
});

test('2. PIN y aprobación en vivo: del PIN a la espera y, sin recargar, a la venta; recargar restaura la sesión', async ({ page, context }) => {
  await activarEquipo(context);
  const operador = await nuevoOperador();
  await page.goto('/');
  await escribirPin(page, operador);
  await page.getByRole('button', { name: 'Ingresar' }).click();

  await expect(page).toHaveURL(/\/espera$/);
  await expect(page.getByRole('heading', { name: 'Tu ingreso está en proceso de aprobación' })).toBeVisible();
  // Con el aviso en vivo conectado el contador dice «Esperando aviso en vivo».
  await expect(page.getByText(/Esperando aviso en vivo · \d\d:\d\d/)).toBeVisible();

  await aprobarIngreso(operador.usuarioId);
  await expect(page).toHaveURL(/\/venta$/);
  await expect(page.getByText(operador.nombre, { exact: true })).toBeVisible();

  await page.reload();
  await expect(page).toHaveURL(/\/venta$/);
  await expect(page.getByText(operador.nombre, { exact: true })).toBeVisible();
});

test('3. rechazo: el administrador rechaza con motivo y la terminal vuelve al PIN mostrándolo', async ({ page, context }) => {
  await activarEquipo(context);
  const operador = await nuevoOperador();
  await page.goto('/');
  await escribirPin(page, operador);
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await expect(page).toHaveURL(/\/espera$/);

  await rechazarIngreso(operador.usuarioId, 'No estás programado hoy');
  await expect(page).toHaveURL(/\/$/);
  await expect(page.getByText(/No estás programado hoy/)).toBeVisible();
  await expect(page.getByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeVisible();
});

test('4. cookies por canal: panel y terminal en el mismo navegador no se cierran ni se revocan entre sí', async ({ page, context }) => {
  await activarEquipo(context);
  const operador = await nuevoOperador();

  // Terminal: operador aprobado en la venta.
  await page.goto('/');
  await escribirPin(page, operador);
  await page.getByRole('button', { name: 'Ingresar' }).click();
  await expect(page).toHaveURL(/\/espera$/);
  await aprobarIngreso(operador.usuarioId);
  await expect(page).toHaveURL(/\/venta$/);

  // Panel (otro puerto, mismo dominio): el administrador ingresa.
  const panel = await context.newPage();
  await panel.goto(`${PANEL_URL}/`);
  await panel.getByLabel('Usuario').fill(ADMIN_USUARIO);
  await panel.getByLabel('Contraseña').fill(adminClave());
  await panel.getByRole('button', { name: 'Ingresar' }).click();
  await expect(panel.getByRole('button', { name: 'Salir' })).toBeVisible();

  const nombres = (await context.cookies()).map((c) => c.name);
  expect(nombres).toContain('grifo_renovacion');
  expect(nombres).toContain('grifo_renovacion_terminal');

  // Renovar en la terminal (recarga) no saca al panel: recargarlo sigue adentro.
  await page.reload();
  await expect(page.getByText(operador.nombre, { exact: true })).toBeVisible();
  await panel.reload();
  await expect(panel.getByRole('button', { name: 'Salir' })).toBeVisible();

  // Salir del panel no cierra la terminal.
  await panel.getByRole('button', { name: 'Salir' }).click();
  await expect(panel.getByRole('button', { name: 'Ingresar' })).toBeVisible();
  await page.reload();
  await expect(page).toHaveURL(/\/venta$/);
  await expect(page.getByText(operador.nombre, { exact: true })).toBeVisible();
  const despues = (await context.cookies()).map((c) => c.name);
  expect(despues).toContain('grifo_renovacion_terminal');
});

const TAMANOS = [
  { ancho: 1280, alto: 800 },
  { ancho: 800, alto: 1280 },
] as const;

test('5. capturas (1280×800 y 800×1280) y áreas táctiles de al menos 44 × 44 px', async ({ browser }) => {
  mkdirSync(CAPTURAS, { recursive: true });
  for (const { ancho, alto } of TAMANOS) {
    const sufijoDeTamano = `${ancho}x${alto}`;
    const contexto = await browser.newContext({ viewport: { width: ancho, height: alto }, baseURL: 'http://localhost:5175', hasTouch: true });
    const pagina = await contexto.newPage();
    // El operador existe antes de abrir el ingreso: la lista se pide al llegar.
    const operador = await nuevoOperador();
    const captura = (nombre: string) => pagina.screenshot({ path: resolve(CAPTURAS, `${nombre}-${sufijoDeTamano}.png`) });

    await pagina.goto('/');
    await expect(pagina).toHaveURL(/\/activar$/);
    await expect(pagina.getByLabel('Referencia del equipo')).toBeVisible();
    await captura('1-activar-referencia');

    const referencia = `Captura ${sufijoDeTamano} ${sufijo()}`;
    await pagina.getByLabel('Referencia del equipo').fill(referencia);
    await pagina.getByRole('button', { name: 'Pedir activación' }).click();
    await expect(pagina.getByText(/^Solicitud N\.º \d+$/)).toBeVisible();
    await captura('2-activar-codigo');

    await pagina.getByLabel('Código de activación').fill(await aprobarActivacion(referencia));
    await pagina.getByRole('button', { name: 'Activar' }).click();
    await expect(pagina.getByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeVisible();

    await pagina.getByRole('button', { name: operador.nombre }).click();
    for (const digito of operador.pin) await pagina.getByRole('button', { name: digito, exact: true }).click();
    await expect(pagina.getByText('4 de 6 dígitos escritos')).toBeAttached();
    await captura('3-ingreso-pin');

    // Cada tecla del teclado y cada tarjeta de operador mide al menos 44 × 44 px.
    const objetivos = [
      ...(await pagina.getByRole('group', { name: 'Teclado del PIN' }).getByRole('button').all()),
      ...(await pagina.locator('.t-operador').all()),
    ];
    expect(objetivos.length).toBeGreaterThanOrEqual(12 + 1);
    for (const objetivo of objetivos) {
      const caja = await objetivo.boundingBox();
      const nombre = (await objetivo.textContent())?.trim();
      expect(caja, `«${nombre}» tiene caja`).not.toBeNull();
      expect(caja!.width, `«${nombre}» ancho`).toBeGreaterThanOrEqual(44);
      expect(caja!.height, `«${nombre}» alto`).toBeGreaterThanOrEqual(44);
    }

    await pagina.getByRole('button', { name: 'Ingresar' }).click();
    await expect(pagina).toHaveURL(/\/espera$/);
    await expect(pagina.getByText(/Esperando aviso en vivo/)).toBeVisible();
    await captura('4-espera');

    await aprobarIngreso(operador.usuarioId);
    await expect(pagina).toHaveURL(/\/venta$/);
    await expect(pagina.getByText(operador.nombre, { exact: true })).toBeVisible();
    await captura('5-venta');

    await liberarTerminal(operador.usuarioId);
    await contexto.close();
  }
});

test('6. con 30 operadores la lista se desplaza por dentro y el título, el PIN, «Ingresar» y el teclado siempre se ven', async ({ browser }) => {
  test.setTimeout(180_000);
  mkdirSync(CAPTURAS, { recursive: true });
  const operadores: Operador[] = [];
  for (let i = 0; i < 30; i++) operadores.push(await nuevoOperador());
  const ultimo = operadores[operadores.length - 1]!;

  for (const { ancho, alto } of TAMANOS) {
    const tamano = `${ancho}x${alto}`;
    const contexto = await browser.newContext({ viewport: { width: ancho, height: alto }, baseURL: 'http://localhost:5175', hasTouch: true });
    const pagina = await contexto.newPage();
    await activarEquipo(contexto);
    await pagina.goto('/');
    await expect(pagina.getByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeVisible();
    await expect(pagina.getByRole('button', { name: ultimo.nombre })).toBeAttached();
    expect(await pagina.locator('.t-operador').count(), 'hay al menos 30 operadores').toBeGreaterThanOrEqual(30);

    // La página no se desplaza: lo que sobra se desplaza dentro de la lista.
    const medidas = await pagina.evaluate(() => ({
      alto: document.documentElement.scrollHeight,
      ventana: window.innerHeight,
      lista: (() => {
        const lista = document.querySelector('.t-operadores')!;
        return { total: lista.scrollHeight, visible: lista.clientHeight };
      })(),
    }));
    expect(medidas.alto, `${tamano}: la página no se desplaza`).toBeLessThanOrEqual(medidas.ventana);
    expect(medidas.lista.total, `${tamano}: la lista sí se desplaza por dentro`).toBeGreaterThan(medidas.lista.visible);

    // Elegir al último (hay que bajarlo dentro de la lista): sigue a la vista y el PIN no se movió.
    await pagina.getByRole('button', { name: ultimo.nombre }).click();
    const tarjeta = await pagina.getByRole('button', { name: ultimo.nombre }).boundingBox();
    const lista = await pagina.locator('.t-operadores').boundingBox();
    expect(tarjeta && lista && tarjeta.y >= lista.y - 1 && tarjeta.y + tarjeta.height <= lista.y + lista.height + 1, 'la tarjeta elegida se ve').toBe(true);

    const dentro = async (nombre: string, objetivo: ReturnType<Page['locator']>) => {
      const caja = await objetivo.boundingBox();
      expect(caja, `«${nombre}» tiene caja`).not.toBeNull();
      expect(caja!.y, `«${nombre}» empieza dentro (${tamano})`).toBeGreaterThanOrEqual(0);
      expect(caja!.y + caja!.height, `«${nombre}» termina dentro (${tamano})`).toBeLessThanOrEqual(alto);
      expect(caja!.x + caja!.width, `«${nombre}» cabe a lo ancho (${tamano})`).toBeLessThanOrEqual(ancho);
    };
    await dentro('título', pagina.getByRole('heading', { level: 2, name: '¿Quién atiende?' }));
    await dentro('puntos del PIN', pagina.locator('.t-pin__puntos'));
    await dentro('Ingresar', pagina.getByRole('button', { name: 'Ingresar', exact: true }));
    for (const tecla of await pagina.getByRole('group', { name: 'Teclado del PIN' }).getByRole('button').all()) {
      await dentro(`tecla ${(await tecla.textContent())?.trim()}`, tecla);
    }
    await pagina.screenshot({ path: resolve(CAPTURAS, `3-ingreso-pin-30-operadores-${tamano}.png`) });
    await contexto.close();
  }
});

// ---------------------------------------------------------------------------------------------------------------
// Parte 3b: la venta

/** Activa el equipo, ingresa con PIN, el administrador aprueba y deja la terminal en la venta. */
async function entrarAVenta(pagina: Page, contexto: BrowserContext): Promise<Operador> {
  await activarEquipo(contexto);
  const operador = await nuevoOperador();
  await pagina.goto('/');
  await escribirPin(pagina, operador);
  await pagina.getByRole('button', { name: 'Ingresar' }).click();
  await expect(pagina).toHaveURL(/\/espera$/);
  await aprobarIngreso(operador.usuarioId);
  await expect(pagina).toHaveURL(/\/venta$/);
  return operador;
}

/** Abre la caja del operador desde la pantalla y devuelve su número. */
async function abrirCaja(pagina: Page, monto = '100,5'): Promise<number> {
  await expect(pagina.getByRole('heading', { name: 'Abre tu caja' })).toBeVisible();
  await pagina.getByLabel('Monto inicial (S/)').fill(monto);
  await pagina.getByRole('button', { name: 'Abrir caja' }).click();
  const rotulo = pagina.getByText(/^Caja #\d+ · abierta a las \d\d:\d\d$/);
  await expect(rotulo).toBeVisible();
  return Number(/#(\d+)/.exec((await rotulo.textContent()) ?? '')![1]);
}


/**
 * Corta la red como en la isla: la primera `POST /ventas` llega al servidor (la venta se registra) pero su respuesta se
 * pierde, y mientras no se reintente la lista de ventas tampoco responde. Devuelve los uuid enviados, en orden.
 */
async function perderLaPrimeraRespuesta(pagina: Page): Promise<string[]> {
  const uuids: string[] = [];
  await pagina.route('**/api/v1/ventas?**', (ruta) => (uuids.length >= 2 ? ruta.continue() : ruta.abort('failed')));
  await pagina.route('**/api/v1/ventas', async (ruta) => {
    const peticion = ruta.request();
    if (peticion.method() !== 'POST') return ruta.continue();
    uuids.push((JSON.parse(peticion.postData() ?? '{}') as { uuid: string }).uuid);
    if (uuids.length === 1) {
      await ruta.fetch();
      return ruta.abort('failed');
    }
    return ruta.continue();
  });
  return uuids;
}

const teclaDeMonto = (pagina: Page, nombre: string) => pagina.getByRole('group', { name: 'Teclado numérico' }).getByRole('button', { name: nombre, exact: true });

let datosDeVenta: DatosDeVenta;
test.beforeAll(async () => {
  datosDeVenta = await prepararVenta();
});

test('7. abre caja y vende S/ 50 en efectivo con boleta: aparece en «Últimas ventas del turno»', async ({ page, context }) => {
  await entrarAVenta(page, context);
  const cajaId = await abrirCaja(page);
  await expect(page.getByText('Aún no hay ventas en este turno')).toBeVisible();

  await page.getByRole('button', { name: /Regular/ }).click();
  await expect(page.getByRole('button', { name: /^Manguera \d+ · / }).first()).toHaveAttribute('aria-pressed', 'true');
  await page.getByRole('button', { name: 'S/ 50', exact: true }).click();
  const generar = page.getByRole('button', { name: 'Generar venta · S/ 50.00' });
  await expect(generar).toBeEnabled();
  await generar.click();

  await expect(page.getByText(/^Venta registrada · \S+ · S\/ 50\.00$/)).toBeVisible();
  const tabla = page.getByRole('table', { name: 'Últimas ventas del turno' });
  await expect(tabla.getByRole('row')).toHaveCount(2);
  await expect(tabla).toContainText('Regular');
  await expect(tabla).toContainText('Efectivo');
  await expect(tabla).toContainText('S/ 50.00');
  const ventas = await ventasDeCaja(cajaId);
  expect(ventas).toHaveLength(1);
  expect(ventas[0]!.total).toBe(50);
  expect(ventas[0]!.pagos[0]!.medio).toBe('EFECTIVO');
});

test('8. vende 5.000 galones con tarjeta: el botón mostró el total de la cotización y la venta lo cobra', async ({ page, context }) => {
  await entrarAVenta(page, context);
  const cajaId = await abrirCaja(page, '0');
  await page.getByRole('button', { name: /Regular/ }).click();
  await page.getByRole('button', { name: 'Volumen', exact: true }).click();
  await teclaDeMonto(page, '5').click();
  // 5 gal a S/ 20.90 = S/ 104.50: lo dijo la API (cotización), no el navegador.
  const generar = page.getByRole('button', { name: 'Generar venta · S/ 104.50' });
  await expect(generar).toBeEnabled();
  await page.getByRole('button', { name: 'Tarjeta', exact: true }).click();
  await generar.click();

  await expect(page.getByText(/^Venta registrada · \S+ · S\/ 104\.50$/)).toBeVisible();
  const ventas = await ventasDeCaja(cajaId);
  expect(ventas).toHaveLength(1);
  expect(ventas[0]!.items[0]!.galones).toBe(5);
  expect(ventas[0]!.total).toBe(104.5);
  expect(ventas[0]!.pagos).toEqual([expect.objectContaining({ medio: 'TARJETA', monto: 104.5 })]);
});

test('9. factura a crédito con placa y kilometraje', async ({ page, context }) => {
  await entrarAVenta(page, context);
  const cajaId = await abrirCaja(page);
  await page.getByRole('button', { name: /Regular/ }).click();
  await page.getByRole('button', { name: 'S/ 100', exact: true }).click();
  await expect(page.getByRole('button', { name: /Crédito/ })).toBeDisabled();
  await page.getByRole('button', { name: 'Factura', exact: true }).click();
  await page.getByLabel('RUC del cliente').fill(datosDeVenta.ruc);
  await expect(page.getByText(/EMPRESA DE PRUEBA/)).toBeVisible();
  await page.getByRole('button', { name: /Crédito/ }).click();
  await expect(page.getByText(/^Disponible S\/ /)).toBeVisible();
  const generar = page.getByRole('button', { name: 'Generar venta · S/ 100.00' });
  await expect(generar).toBeDisabled();
  await page.getByLabel('Placa').selectOption({ label: datosDeVenta.placa });
  await page.getByLabel('Kilometraje').fill('45210');
  await expect(generar).toBeEnabled();
  await generar.click();

  await expect(page.getByText(/^Venta registrada · \S+ · S\/ 100\.00$/)).toBeVisible();
  const ventas = await ventasDeCaja(cajaId);
  expect(ventas).toHaveLength(1);
  expect(ventas[0]!.pagos[0]!.medio).toBe('CREDITO');
  expect(ventas[0]!.placa).toBe(datosDeVenta.placa);
  expect(ventas[0]!.kilometraje).toBe(45210);
});

test('10. red cortada: la API registra la venta pero la respuesta se pierde; el reintento con el mismo uuid deja una sola venta', async ({ page, context }) => {
  await entrarAVenta(page, context);
  const cajaId = await abrirCaja(page);
  const uuids = await perderLaPrimeraRespuesta(page);

  await page.getByRole('button', { name: /Regular/ }).click();
  await page.getByRole('button', { name: 'S/ 100', exact: true }).click();
  await page.getByRole('button', { name: 'Generar venta · S/ 100.00' }).click();

  const aviso = page.getByRole('status').filter({ hasText: 'Venta por confirmar.' });
  await expect(aviso).toContainText('Se cortó la red al registrar S/ 100.00 de Regular');
  await expect(aviso).toContainText('intento 2 de 5');
  await expect(page.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
  await expect(page.getByRole('table', { name: 'Últimas ventas del turno' })).toContainText('Por confirmar');

  await expect(page.getByText(/^Venta registrada · \S+ · S\/ 100\.00$/)).toBeVisible();
  await expect(page.getByText('Venta por confirmar.')).toHaveCount(0);
  expect(uuids).toHaveLength(2);
  expect(uuids[1]).toBe(uuids[0]);
  // Una sola venta en la API y una sola fila en pantalla.
  expect(await ventasDeCaja(cajaId)).toHaveLength(1);
  await expect(page.getByRole('table', { name: 'Últimas ventas del turno' }).getByRole('row')).toHaveCount(2);
  await expect(page.getByText('Por confirmar')).toHaveCount(0);
});

test('11. capturas de la venta (1280×800 y 800×1280): formulario lleno, por confirmar y registrada; teclas de al menos 44 × 44 px', async ({ browser }) => {
  test.setTimeout(120_000);
  mkdirSync(CAPTURAS, { recursive: true });
  for (const { ancho, alto } of TAMANOS) {
    const tamano = `${ancho}x${alto}`;
    const contexto = await browser.newContext({ viewport: { width: ancho, height: alto }, baseURL: 'http://localhost:5175', hasTouch: true });
    const pagina = await contexto.newPage();
    await entrarAVenta(pagina, contexto);
    const cajaId = await abrirCaja(pagina);
    await pagina.screenshot({ path: resolve(CAPTURAS, `6-venta-abrir-caja-${tamano}.png`) });

    await perderLaPrimeraRespuesta(pagina);

    await pagina.getByRole('button', { name: /Regular/ }).click();
    await pagina.getByRole('button', { name: 'S/ 100', exact: true }).click();
    await pagina.getByRole('button', { name: 'Factura', exact: true }).click();
    await pagina.getByLabel('RUC del cliente').fill(datosDeVenta.ruc);
    await expect(pagina.getByText(/EMPRESA DE PRUEBA/)).toBeVisible();
    await pagina.getByRole('button', { name: /Crédito/ }).click();
    await pagina.getByLabel('Placa').selectOption({ label: datosDeVenta.placa });
    await pagina.getByLabel('Kilometraje').fill('45210');
    await expect(pagina.getByRole('button', { name: 'Generar venta · S/ 100.00' })).toBeEnabled();
    await pagina.screenshot({ path: resolve(CAPTURAS, `7-venta-llena-${tamano}.png`) });

    // Todo lo que se toca mide al menos 44 × 44 px (los campos de texto, 44 de alto).
    const tocables = [
      ...(await pagina.getByRole('group', { name: 'Teclado numérico' }).getByRole('button').all()),
      ...(await pagina.getByRole('group', { name: 'Vender por' }).getByRole('button').all()),
      ...(await pagina.locator('.t-combustible, .t-chip, .t-atajo, .t-opcion, .t-generar').all()),
      pagina.getByLabel('Kilometraje'),
      pagina.getByLabel('RUC del cliente'),
      pagina.getByLabel('Placa'),
    ];
    expect(tocables.length).toBeGreaterThanOrEqual(12 + 2 + 8);
    for (const objetivo of tocables) {
      const caja = await objetivo.boundingBox();
      const nombre = ((await objetivo.textContent()) ?? '').trim().slice(0, 30);
      expect(caja, `«${nombre}» tiene caja`).not.toBeNull();
      expect(caja!.width, `«${nombre}» ancho (${tamano})`).toBeGreaterThanOrEqual(44);
      expect(caja!.height, `«${nombre}» alto (${tamano})`).toBeGreaterThanOrEqual(44);
    }

    await pagina.getByRole('button', { name: 'Generar venta · S/ 100.00' }).click();
    await expect(pagina.getByText('Venta por confirmar.')).toBeVisible();
    await pagina.screenshot({ path: resolve(CAPTURAS, `8-venta-por-confirmar-${tamano}.png`) });

    await expect(pagina.getByText(/^Venta registrada · \S+ · S\/ 100\.00$/)).toBeVisible();
    await pagina.screenshot({ path: resolve(CAPTURAS, `9-venta-registrada-${tamano}.png`) });
    expect(await ventasDeCaja(cajaId)).toHaveLength(1);

    await liberarTerminal(...operadoresCreados.splice(0));
    await contexto.close();
  }
});

test('12. diseño: en 1280×800 la columna de venta cabe sin desplazar la página (de «01 · Combustible» a «Generar venta») y el aviso «por confirmar» y el botón siempre se ven; en 800×1280 el botón y el aviso siguen a la vista', async ({ browser }) => {
  test.setTimeout(120_000);
  mkdirSync(CAPTURAS, { recursive: true });
  for (const { ancho, alto } of TAMANOS) {
    const tamano = `${ancho}x${alto}`;
    const contexto = await browser.newContext({ viewport: { width: ancho, height: alto }, baseURL: 'http://localhost:5175', hasTouch: true });
    const pagina = await contexto.newPage();
    await entrarAVenta(pagina, contexto);
    await abrirCaja(pagina);

    const dentroDeLaVentana = async (nombre: string, objetivo: ReturnType<Page['locator']>) => {
      const caja = await objetivo.boundingBox();
      expect(caja, `«${nombre}» tiene caja (${tamano})`).not.toBeNull();
      expect(caja!.y, `«${nombre}» empieza dentro (${tamano})`).toBeGreaterThanOrEqual(0);
      expect(caja!.y + caja!.height, `«${nombre}» termina dentro (${tamano})`).toBeLessThanOrEqual(alto + 1);
    };
    const sinDesplazarLaPagina = async (donde: string) => {
      const medidas = await pagina.evaluate(() => ({ pagina: document.documentElement.scrollHeight, ventana: window.innerHeight }));
      if (ancho >= 1024) expect(medidas.pagina, `${donde}: la página no se desplaza (${tamano})`).toBeLessThanOrEqual(medidas.ventana);
    };

    // 1. Formulario básico: todo, de «01 · Combustible» a «Generar venta», sin desplazar nada.
    await pagina.getByRole('button', { name: /Regular/ }).click();
    await pagina.getByRole('button', { name: 'S/ 100', exact: true }).click();
    await expect(pagina.getByRole('button', { name: 'Generar venta · S/ 100.00' })).toBeEnabled();
    await sinDesplazarLaPagina('formulario básico');
    for (const encabezado of ['01 · Combustible', '02 · Monto', '03 · Medio de pago', '04 · Comprobante']) {
      await dentroDeLaVentana(encabezado, pagina.getByRole('heading', { name: encabezado }));
    }
    await dentroDeLaVentana('Generar venta', pagina.getByRole('button', { name: /^Generar venta/ }));
    if (ancho >= 1024) {
      const columna = await pagina.locator('.t-venta__principal').evaluate((el) => ({ total: el.scrollHeight, visible: el.clientHeight }));
      expect(columna.total, `la columna de venta no se desplaza (${tamano})`).toBeLessThanOrEqual(columna.visible);
    }
    await pagina.screenshot({ path: resolve(CAPTURAS, `10-venta-sin-desplazar-${tamano}.png`) });

    // 2. Con crédito (más campos), la venta por confirmar y su aviso: el aviso y el botón siguen a la vista.
    await perderLaPrimeraRespuesta(pagina);
    await pagina.getByRole('button', { name: 'Factura', exact: true }).click();
    await pagina.getByLabel('RUC del cliente').fill(datosDeVenta.ruc);
    await expect(pagina.getByText(/EMPRESA DE PRUEBA/)).toBeVisible();
    await pagina.getByRole('button', { name: /Crédito/ }).click();
    await pagina.getByLabel('Placa').selectOption({ label: datosDeVenta.placa });
    await pagina.getByLabel('Kilometraje').fill('45210');
    await expect(pagina.getByRole('button', { name: 'Generar venta · S/ 100.00' })).toBeEnabled();
    await sinDesplazarLaPagina('con crédito');
    if (ancho >= 1024) {
      const columna = await pagina.locator('.t-venta__principal').evaluate((el) => ({ total: el.scrollHeight, visible: el.clientHeight }));
      expect(columna.total, `con crédito la columna de venta tampoco se desplaza (${tamano})`).toBeLessThanOrEqual(columna.visible);
    }
    await dentroDeLaVentana('Generar venta (crédito)', pagina.getByRole('button', { name: /^Generar venta/ }));
    await pagina.screenshot({ path: resolve(CAPTURAS, `11-venta-credito-${tamano}.png`) });

    await pagina.getByRole('button', { name: 'Generar venta · S/ 100.00' }).click();
    const aviso = pagina.getByRole('status').filter({ hasText: 'Venta por confirmar.' });
    await expect(aviso).toBeVisible();
    await dentroDeLaVentana('aviso «Venta por confirmar»', aviso);
    await dentroDeLaVentana('Generar venta (por confirmar)', pagina.getByRole('button', { name: /^Generar venta/ }));
    await sinDesplazarLaPagina('por confirmar');
    await pagina.screenshot({ path: resolve(CAPTURAS, `12-venta-por-confirmar-visible-${tamano}.png`) });
    await expect(pagina.getByText(/^Venta registrada · /)).toBeVisible();

    // 3. Sin conexión: el aviso queda arriba, a la vista.
    await contexto.setOffline(true);
    await pagina.evaluate(() => window.dispatchEvent(new Event('offline')));
    const sinConexion = pagina.getByRole('alert').filter({ hasText: 'Sin conexión con el servidor.' });
    await expect(sinConexion).toBeVisible();
    await dentroDeLaVentana('aviso «Sin conexión»', sinConexion);
    await dentroDeLaVentana('Generar venta (sin conexión)', pagina.getByRole('button', { name: /^Generar venta/ }));
    await pagina.screenshot({ path: resolve(CAPTURAS, `13-venta-sin-conexion-${tamano}.png`) });
    await contexto.setOffline(false);

    await liberarTerminal(...operadoresCreados.splice(0));
    await contexto.close();
  }
});

// ---------------------------------------------------------------------------------------------------------------
// Parte 3c: jornada, caja, avisos en vivo y la aplicación guardada

/** Entra a la venta con la caja abierta y devuelve el operador y el número de la caja. */
async function ventaConCaja(pagina: Page, contexto: BrowserContext, monto = '100,5') {
  const operador = await entrarAVenta(pagina, contexto);
  const cajaId = await abrirCaja(pagina, monto);
  return { operador, cajaId };
}

test('13. la cabecera muestra la jornada con un contador que corre; entregar caja con el efectivo declarado pide abrir otra', async ({ page, context }) => {
  const { cajaId } = await ventaConCaja(page, context);
  const contador = page.locator('.t-jornada__contador');
  await expect(contador).toHaveText(/^\d\d:\d\d:\d\d$/);
  const antes = await contador.textContent();
  await expect.poll(async () => contador.textContent(), { timeout: 5000 }).not.toBe(antes);
  await expect(page.getByText(/^((turno hasta las|extra desde las) \d\d:\d\d|sin turno programado)$/)).toBeVisible();

  await page.getByRole('button', { name: 'Entregar caja' }).click();
  const dialogo = page.getByRole('dialog', { name: 'Entregar caja' });
  await expect(dialogo.getByText('Efectivo esperado S/ 100.50')).toBeVisible();
  await dialogo.getByLabel('Efectivo que entregas (S/)').fill('100,5');
  await dialogo.getByLabel('Observación').fill('Todo conforme');
  await dialogo.getByRole('button', { name: 'Entregar' }).click();

  await expect(page.getByText(`Caja #${cajaId} entregada · declaraste S/ 100.50`)).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Abre tu caja' })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Resumen de caja' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Entregar caja' })).toHaveCount(0);
});

test('14. «Cerrar turno» advierte de la caja abierta, deja entregarla y cierra la jornada: el ingreso dice cuánto se trabajó', async ({ page, context }) => {
  await ventaConCaja(page, context);
  await page.getByRole('button', { name: 'Cerrar turno' }).click();
  const dialogo = page.getByRole('dialog', { name: 'Cerrar turno' });
  await expect(dialogo.getByText(/^Tu caja #\d+ sigue abierta: entrégala antes de cerrar el turno$/)).toBeVisible();
  await dialogo.getByRole('button', { name: 'Entregar caja' }).click();
  const entrega = page.getByRole('dialog', { name: 'Entregar caja' });
  await entrega.getByLabel('Efectivo que entregas (S/)').fill('100.50');
  await entrega.getByRole('button', { name: 'Entregar' }).click();
  await expect(page.getByRole('heading', { name: 'Abre tu caja' })).toBeVisible();

  await page.getByRole('button', { name: 'Cerrar turno' }).click();
  await expect(page.getByRole('dialog', { name: 'Cerrar turno' }).getByText('Se cierra tu jornada y sales de la terminal')).toBeVisible();
  await page.getByRole('dialog', { name: 'Cerrar turno' }).getByRole('button', { name: 'Cerrar turno' }).click();
  await expect(page).toHaveURL(/\/$/);
  await expect(page.getByText(/^Turno cerrado: trabajaste \d+ h \d+ min$/)).toBeVisible();
});

test('15. el administrador cambia el precio: la terminal lo muestra sin recargar, vuelve a cotizar y la venta usa el precio nuevo', async ({ page, context }) => {
  const { cajaId } = await ventaConCaja(page, context);
  try {
    await page.getByRole('button', { name: /Regular/ }).click();
    await page.getByRole('button', { name: 'S/ 100', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Generar venta · S/ 100.00' })).toBeEnabled();
    await expect(page.locator('.t-monto__equivale strong')).toHaveText('4.785 gal');

    await cambiarPrecioDelCombustible(21.5);
    await expect(page.getByText('Nuevo precio de Regular: S/ 21.50')).toBeVisible();
    await expect(page.getByRole('button', { name: /Regular.*S\/ 21\.50 \/ gal/ })).toBeVisible();
    await expect(page.locator('.t-monto__equivale strong')).toHaveText('4.651 gal');
    const generar = page.getByRole('button', { name: 'Generar venta · S/ 100.00' });
    await expect(generar).toBeEnabled();
    await generar.click();
    await expect(page.getByText(/^Venta registrada · \S+ · S\/ 100\.00$/)).toBeVisible();

    const ventas = await ventasDeCaja(cajaId);
    expect(ventas).toHaveLength(1);
    expect(ventas[0]!.items[0]!.galones).toBeCloseTo(100 / 21.5, 2);
  } finally {
    await cambiarPrecioDelCombustible(20.9);
  }
});

test('16. el administrador bloquea y desbloquea la estación: el formulario se deshabilita y vuelve sin perder lo escrito', async ({ page, context }) => {
  await ventaConCaja(page, context);
  try {
    await page.getByRole('button', { name: /Regular/ }).click();
    await page.getByRole('button', { name: 'S/ 50', exact: true }).click();
    const generar = page.getByRole('button', { name: 'Generar venta · S/ 50.00' });
    await expect(generar).toBeEnabled();

    await bloquearEstacion(true);
    await expect(page.getByText('Estación bloqueada: Cierre de inventario')).toBeVisible();
    await expect(page.getByRole('button', { name: /^Generar venta/ })).toBeDisabled();
    await expect(teclaDeMonto(page, '5')).toBeDisabled();

    await bloquearEstacion(false);
    await expect(page.getByText(/Estación bloqueada/)).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Generar venta · S/ 50.00' })).toBeEnabled();
    await expect(page.getByRole('status', { name: 'Monto' })).toHaveText('S/ 50');
    await expect(page.getByRole('button', { name: /Regular/ })).toHaveAttribute('aria-pressed', 'true');
  } finally {
    await bloquearEstacion(false);
  }
});

test('17. con el service worker (build de producción) recargar sin red abre la terminal con su estado, sin la página de error del navegador', async ({ browser }) => {
  test.setTimeout(90_000);
  const contexto = await browser.newContext({ baseURL: 'http://localhost:5177' });
  const pagina = await contexto.newPage();
  try {
    await activarEquipo(contexto);
    await pagina.goto('/');
    await expect(pagina.getByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeVisible();
    // Registrado y controlando la página; lo que cargó ya está guardado.
    await pagina.evaluate(() => navigator.serviceWorker.ready);
    await pagina.reload();
    await expect.poll(() => pagina.evaluate(() => navigator.serviceWorker.controller !== null)).toBe(true);
    const guardadasEnCache = () =>
      pagina.evaluate(async () => {
        const nombres = (await caches.keys()).filter((n) => n.startsWith('grifo-terminal-'));
        const rutas: string[] = [];
        for (const nombre of nombres) rutas.push(...(await (await caches.open(nombre)).keys()).map((p) => new URL(p.url).pathname));
        return { nombres, rutas };
      });
    await expect.poll(async () => (await guardadasEnCache()).rutas.length).toBeGreaterThan(2);
    // El service worker no guarda nada de /api/ y el caché es de esta compilación (no el marcador sin reemplazar).
    const { nombres, rutas: guardadas } = await guardadasEnCache();
    expect(nombres).toHaveLength(1);
    expect(nombres[0]).not.toContain('__VERSION');
    expect(guardadas.some((ruta) => ruta.startsWith('/api/'))).toBe(false);
    expect(guardadas).toContain('/index.html');

    await contexto.setOffline(true);
    await pagina.reload();
    await expect(pagina.locator('#raiz')).not.toBeEmpty();
    await expect(pagina.getByText(/Sin conexión/).first()).toBeVisible();
    mkdirSync(CAPTURAS, { recursive: true });
    await pagina.screenshot({ path: resolve(CAPTURAS, '18-sin-red-con-service-worker.png') });
  } finally {
    await contexto.close();
  }
});

test('18. capturas de la venta con la columna lateral completa y de los diálogos de entrega y de cerrar turno (1280×800 y 800×1280)', async ({ browser }) => {
  test.setTimeout(120_000);
  mkdirSync(CAPTURAS, { recursive: true });
  for (const { ancho, alto } of TAMANOS) {
    const tamano = `${ancho}x${alto}`;
    const contexto = await browser.newContext({ viewport: { width: ancho, height: alto }, baseURL: 'http://localhost:5175', hasTouch: true });
    const pagina = await contexto.newPage();
    await entrarAVenta(pagina, contexto);
    await abrirCaja(pagina);
    await pagina.getByRole('button', { name: /Regular/ }).click();
    await pagina.getByRole('button', { name: 'S/ 100', exact: true }).click();
    await pagina.getByRole('button', { name: 'Generar venta · S/ 100.00' }).click();
    await expect(pagina.getByText(/^Venta registrada · /)).toBeVisible();

    const lateral = pagina.getByRole('complementary', { name: 'Turno' });
    await expect(lateral.getByRole('heading', { name: 'Actividad de la isla' })).toBeVisible();
    await expect(lateral.getByRole('heading', { name: 'Últimas ventas del turno' })).toBeVisible();
    await expect(lateral.getByRole('region', { name: 'Resumen de caja' })).toContainText('1 venta');
    await expect(lateral.getByRole('region', { name: 'Resumen de caja' })).toContainText('S/ 100.00');
    if (ancho >= 1024) {
      const medidas = await pagina.evaluate(() => ({ pagina: document.documentElement.scrollHeight, ventana: window.innerHeight }));
      expect(medidas.pagina, `la página no se desplaza (${tamano})`).toBeLessThanOrEqual(medidas.ventana);
      const columna = await pagina.locator('.t-venta__principal').evaluate((el) => ({ total: el.scrollHeight, visible: el.clientHeight }));
      expect(columna.total, `la columna de venta no se desplaza (${tamano})`).toBeLessThanOrEqual(columna.visible);
    }
    await pagina.screenshot({ path: resolve(CAPTURAS, `14-venta-lateral-completa-${tamano}.png`) });

    await pagina.getByRole('button', { name: 'Cerrar turno' }).click();
    await expect(pagina.getByRole('dialog', { name: 'Cerrar turno' })).toBeVisible();
    await pagina.screenshot({ path: resolve(CAPTURAS, `15-dialogo-cerrar-turno-${tamano}.png`) });
    await pagina.getByRole('dialog', { name: 'Cerrar turno' }).getByRole('button', { name: 'Entregar caja' }).click();
    await expect(pagina.getByRole('dialog', { name: 'Entregar caja' })).toBeVisible();
    await pagina.screenshot({ path: resolve(CAPTURAS, `16-dialogo-entregar-caja-${tamano}.png`) });

    await liberarTerminal(...operadoresCreados.splice(0));
    await contexto.close();
  }
});

test('19. con crédito y el aviso «Sin conexión» a la vista, el botón fijo no tapa la fila de placa y kilometraje', async ({ browser }) => {
  test.setTimeout(90_000);
  const contexto = await browser.newContext({ viewport: { width: 1280, height: 800 }, baseURL: 'http://localhost:5175', hasTouch: true });
  const pagina = await contexto.newPage();
  try {
    await entrarAVenta(pagina, contexto);
    await abrirCaja(pagina);
    await pagina.getByRole('button', { name: /Regular/ }).click();
    await pagina.getByRole('button', { name: 'S/ 100', exact: true }).click();
    await pagina.getByRole('button', { name: 'Factura', exact: true }).click();
    await pagina.getByLabel('RUC del cliente').fill(datosDeVenta.ruc);
    await expect(pagina.getByText(/EMPRESA DE PRUEBA/)).toBeVisible();
    await pagina.getByRole('button', { name: /Crédito/ }).click();
    await contexto.setOffline(true);
    await pagina.evaluate(() => window.dispatchEvent(new Event('offline')));
    await expect(pagina.getByRole('alert').filter({ hasText: 'Sin conexión con el servidor.' })).toBeVisible();

    for (const campo of ['Placa', 'Kilometraje']) {
      const control = pagina.getByLabel(campo);
      await control.scrollIntoViewIfNeeded();
      const c = (await control.boundingBox())!;
      const boton = (await pagina.getByRole('button', { name: /^Generar venta/ }).boundingBox())!;
      const aviso = (await pagina.getByRole('alert').filter({ hasText: 'Sin conexión con el servidor.' }).boundingBox())!;
      expect(c.y + c.height, `«${campo}» queda sobre el botón fijo`).toBeLessThanOrEqual(boton.y + 1);
      expect(c.y, `«${campo}» queda bajo el aviso fijo`).toBeGreaterThanOrEqual(aviso.y + aviso.height - 1);
    }
    await pagina.screenshot({ path: resolve(CAPTURAS, '17-credito-con-aviso-1280x800.png') });
    await contexto.setOffline(false);
  } finally {
    await liberarTerminal(...operadoresCreados.splice(0));
    await contexto.close();
  }
});

test('20. un operador con la sesión abierta recarga sin red y al volver la red sigue en la venta, sin teclear el PIN', async ({ browser }) => {
  test.setTimeout(90_000);
  const contexto = await browser.newContext({ baseURL: 'http://localhost:5177' });
  const pagina = await contexto.newPage();
  try {
    await activarEquipo(contexto);
    const operador = await nuevoOperador();
    await pagina.goto('/');
    await expect(pagina.getByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeVisible();
    await pagina.evaluate(() => navigator.serviceWorker.ready);
    await pagina.reload();
    await expect.poll(() => pagina.evaluate(() => navigator.serviceWorker.controller !== null)).toBe(true);
    await escribirPin(pagina, operador);
    await pagina.getByRole('button', { name: 'Ingresar' }).click();
    await expect(pagina).toHaveURL(/\/espera$/);
    await aprobarIngreso(operador.usuarioId);
    await expect(pagina).toHaveURL(/\/venta$/);
    await expect(pagina.getByRole('heading', { name: 'Abre tu caja' })).toBeVisible();

    await contexto.setOffline(true);
    await pagina.reload();
    await expect(pagina.getByText('Sin conexión; recuperando tu sesión…')).toBeVisible();
    await expect(pagina.getByRole('heading', { name: '¿Quién atiende?' })).toHaveCount(0);

    await contexto.setOffline(false);
    await expect(pagina.getByRole('heading', { name: 'Abre tu caja' })).toBeVisible();
    await expect(pagina).toHaveURL(/\/venta$/);
    await expect(pagina.getByText(operador.nombre, { exact: true })).toBeVisible();
  } finally {
    await liberarTerminal(...operadoresCreados.splice(0));
    await contexto.close();
  }
});
