import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { BASE, PANEL, cotizacionDe, montar, ventaLista } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

/** El panel pide la caja mientras no se entregó; después, sin caja (como lo deja la API). */
function conEntrega(entregas: unknown[] = []) {
  let entregada = false;
  ventaLista();
  servidor.use(
    http.get(`${BASE}/api/v1/terminales/actual`, () => HttpResponse.json(entregada ? { ...PANEL, caja: null } : PANEL)),
    http.post(`${BASE}/api/v1/cajas/actual/entrega`, async ({ request }) => {
      entregas.push(await request.json());
      entregada = true;
      return HttpResponse.json({ ...PANEL.caja, estado: 'ENTREGADO', efectivoDeclarado: 1620 });
    }),
  );
}

async function abrirEntrega(usuaria: ReturnType<typeof userEvent.setup>) {
  await usuaria.click(await screen.findByRole('button', { name: 'Entregar caja' }));
  return screen.findByRole('dialog');
}

describe('Entregar caja', () => {
  it('el diálogo muestra el efectivo esperado de la API y no calcula ninguna diferencia', async () => {
    conEntrega();
    montar('/venta');
    const dialogo = await abrirEntrega(userEvent.setup());
    expect(within(dialogo).getByText('Efectivo esperado S/ 1,620.00')).toBeInTheDocument();
    expect(within(dialogo).queryByText(/diferencia/i)).not.toBeInTheDocument();
  });

  it('«12,5» se envía como «12.50», con la observación, y tras entregar pide abrir otra caja', async () => {
    const entregas: unknown[] = [];
    conEntrega(entregas);
    montar('/venta');
    const usuaria = userEvent.setup();
    const dialogo = await abrirEntrega(usuaria);
    await usuaria.type(within(dialogo).getByLabelText('Efectivo que entregas (S/)'), '12,5');
    await usuaria.type(within(dialogo).getByLabelText('Observación'), 'Faltó sencillo');
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Entregar' }));
    expect(await screen.findByRole('heading', { name: 'Abre tu caja' })).toBeInTheDocument();
    expect(entregas).toEqual([{ efectivoDeclarado: '12.50', observacion: 'Faltó sencillo' }]);
    expect(screen.getByText('Caja #128 entregada · declaraste S/ 12.50')).toBeInTheDocument();
    // El resumen de la caja anterior ya no está.
    expect(screen.queryByRole('region', { name: 'Resumen de caja' })).not.toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('sin observación no la envía', async () => {
    const entregas: unknown[] = [];
    conEntrega(entregas);
    montar('/venta');
    const usuaria = userEvent.setup();
    const dialogo = await abrirEntrega(usuaria);
    await usuaria.type(within(dialogo).getByLabelText('Efectivo que entregas (S/)'), '0');
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Entregar' }));
    await screen.findByRole('heading', { name: 'Abre tu caja' });
    expect(entregas).toEqual([{ efectivoDeclarado: '0.00' }]);
  });

  it('vacío o con 3 decimales no se envía y lo dice', async () => {
    const entregas: unknown[] = [];
    conEntrega(entregas);
    montar('/venta');
    const usuaria = userEvent.setup();
    const dialogo = await abrirEntrega(usuaria);
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Entregar' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('Escribe el efectivo que entregas');
    await usuaria.type(within(dialogo).getByLabelText('Efectivo que entregas (S/)'), '10.555');
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Entregar' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('hasta 2 decimales');
    expect(entregas).toEqual([]);
  });

  it('sin conexión el operador sigue con la caja y puede reintentar', async () => {
    let fallar = true;
    ventaLista();
    servidor.use(http.post(`${BASE}/api/v1/cajas/actual/entrega`, () => (fallar ? HttpResponse.error() : HttpResponse.json(PANEL.caja))));
    montar('/venta');
    const usuaria = userEvent.setup();
    const dialogo = await abrirEntrega(usuaria);
    await usuaria.type(within(dialogo).getByLabelText('Efectivo que entregas (S/)'), '5');
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Entregar' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('No se pudo entregar la caja; revisa la conexión y reintenta');
    expect(screen.queryByRole('heading', { name: 'Abre tu caja' })).not.toBeInTheDocument();
    fallar = false;
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Entregar' }));
    await waitFor(() => expect(screen.queryByText(/No se pudo entregar/)).not.toBeInTheDocument());
  });

  it('con una venta sin resolver «Entregar caja» y «Cerrar turno» están bloqueados con el motivo a la vista', async () => {
    ventaLista();
    servidor.use(
      http.post(`${BASE}/api/v1/ventas/cotizacion`, () => HttpResponse.json(cotizacionDe(11, 100, 4.785))),
      http.post(`${BASE}/api/v1/ventas`, () => HttpResponse.error()),
    );
    montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: /Regular/ }));
    const teclado = within(screen.getByRole('group', { name: 'Teclado numérico' }));
    for (const digito of '100') await usuaria.click(teclado.getByRole('button', { name: digito }));
    await usuaria.click(await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' }));
    expect(await screen.findByText('Hay una venta sin resolver: resuélvela antes de salir, entregar la caja o cerrar el turno')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Entregar caja' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Cerrar turno' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Salir' })).toBeDisabled();
  });

  it('vender en una caja que ya no está abierta: la API rechaza y la terminal pide abrir otra caja', async () => {
    let entregada = false;
    ventaLista();
    servidor.use(
      http.get(`${BASE}/api/v1/terminales/actual`, () => HttpResponse.json(entregada ? { ...PANEL, caja: null } : PANEL)),
      http.post(`${BASE}/api/v1/ventas/cotizacion`, () => HttpResponse.json(cotizacionDe(11, 100, 4.785))),
      http.post(`${BASE}/api/v1/ventas`, () => {
        entregada = true;
        return HttpResponse.json({ title: 'Regla de negocio', status: 422, detail: 'No tienes una caja abierta' }, { status: 422 });
      }),
    );
    montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: /Regular/ }));
    const teclado = within(screen.getByRole('group', { name: 'Teclado numérico' }));
    for (const digito of '100') await usuaria.click(teclado.getByRole('button', { name: digito }));
    await usuaria.click(await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' }));
    expect(await screen.findByRole('heading', { name: 'Abre tu caja' })).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Resumen de caja' })).not.toBeInTheDocument();
  });
});
