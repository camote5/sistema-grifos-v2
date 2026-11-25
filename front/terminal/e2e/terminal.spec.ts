import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import { mkdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  ADMIN_USUARIO,
  PANEL_URL,
  activarEquipo,
  adminClave,
  aprobarActivacion,
  aprobarIngreso,
  crearOperador,
  liberarTerminal,
  rechazarIngreso,
  sufijo,
} from './apoyo';
import type { Operador } from './apoyo';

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
  await expect(page.getByText(`Hola, ${operador.nombre}`)).toBeVisible();

  await page.reload();
  await expect(page).toHaveURL(/\/venta$/);
  await expect(page.getByText(`Hola, ${operador.nombre}`)).toBeVisible();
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
  await expect(page.getByText(`Hola, ${operador.nombre}`)).toBeVisible();
  await panel.reload();
  await expect(panel.getByRole('button', { name: 'Salir' })).toBeVisible();

  // Salir del panel no cierra la terminal.
  await panel.getByRole('button', { name: 'Salir' }).click();
  await expect(panel.getByRole('button', { name: 'Ingresar' })).toBeVisible();
  await page.reload();
  await expect(page).toHaveURL(/\/venta$/);
  await expect(page.getByText(`Hola, ${operador.nombre}`)).toBeVisible();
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
    await expect(pagina.getByText(`Hola, ${operador.nombre}`)).toBeVisible();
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
