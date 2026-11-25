import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { BASE, CAJA, PANEL, equipoActivado, montar, sinSesion, ventaLista } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

const SIN_CAJA = { ...PANEL, caja: null };

describe('Venta · cabecera y caja', () => {
  it('al recargar con la cookie de la terminal la sesión se restaura y abre aquí', async () => {
    ventaLista();
    montar('/venta');
    expect(await screen.findByText('Rosa Paz')).toBeInTheDocument();
    expect(screen.getByText('Terminal T-03 · Isla 3')).toBeInTheDocument();
    expect(screen.getByText('Estación E01')).toBeInTheDocument();
    expect(screen.getByText('Operador')).toBeInTheDocument();
    expect(screen.getByText('RP')).toBeInTheDocument();
  });

  it('con caja abierta dice su número y la hora de apertura', async () => {
    ventaLista();
    montar('/venta');
    expect(await screen.findByText('Caja #128 · abierta a las 06:00')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Abre tu caja' })).not.toBeInTheDocument();
  });

  it('la conexión se lee en la cabecera: «Reconectando» mientras el aviso en vivo no abre', async () => {
    ventaLista();
    montar('/venta');
    expect(await screen.findByText('Reconectando')).toBeInTheDocument();
  });

  it('sin sesión lleva al ingreso', async () => {
    equipoActivado();
    sinSesion();
    const { enrutador } = montar('/venta');
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
  });

  it('«Salir» cierra la sesión y vuelve al ingreso', async () => {
    ventaLista();
    servidor.use(http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })));
    const { enrutador } = montar('/venta');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Salir' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
  });

  it('sin caja abierta pide el monto inicial; con «150,5» envía «150.50» como texto y muestra la venta', async () => {
    let cajaAbierta = false;
    let cuerpo: unknown;
    ventaLista();
    servidor.use(
      http.get(`${BASE}/api/v1/terminales/actual`, () => HttpResponse.json(cajaAbierta ? PANEL : SIN_CAJA)),
      http.post(`${BASE}/api/v1/cajas`, async ({ request }) => {
        cuerpo = await request.json();
        cajaAbierta = true;
        return HttpResponse.json(CAJA, { status: 201 });
      }),
    );
    montar('/venta');
    const usuaria = userEvent.setup();
    expect(await screen.findByRole('heading', { name: 'Abre tu caja' })).toBeInTheDocument();
    await usuaria.type(screen.getByLabelText('Monto inicial (S/)'), '150,5');
    await usuaria.click(screen.getByRole('button', { name: 'Abrir caja' }));
    expect(await screen.findByText('Caja #128 · abierta a las 06:00')).toBeInTheDocument();
    expect(cuerpo).toEqual({ montoInicial: '150.50' });
    expect(screen.queryByRole('heading', { name: 'Abre tu caja' })).not.toBeInTheDocument();
  });

  it('un monto con más de 2 decimales no se envía', async () => {
    ventaLista(SIN_CAJA);
    montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.type(await screen.findByLabelText('Monto inicial (S/)'), '10.555');
    await usuaria.click(screen.getByRole('button', { name: 'Abrir caja' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Escribe un monto con hasta 2 decimales');
  });

  it('un 409 («ya tienes una caja abierta») vuelve a pedir el panel y muestra la venta', async () => {
    let paneles = 0;
    ventaLista();
    servidor.use(
      http.get(`${BASE}/api/v1/terminales/actual`, () => {
        paneles += 1;
        return HttpResponse.json(paneles === 1 ? SIN_CAJA : PANEL);
      }),
      http.post(`${BASE}/api/v1/cajas`, () =>
        HttpResponse.json({ title: 'Conflicto', status: 409, detail: 'Ya tienes una caja abierta' }, { status: 409 }),
      ),
    );
    montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.type(await screen.findByLabelText('Monto inicial (S/)'), '0');
    await usuaria.click(screen.getByRole('button', { name: 'Abrir caja' }));
    expect(await screen.findByText('Caja #128 · abierta a las 06:00')).toBeInTheDocument();
    expect(paneles).toBe(2);
  });

  it('con la estación bloqueada avisa el motivo y deshabilita la apertura', async () => {
    ventaLista({ ...SIN_CAJA, estacionBloqueada: true, bloqueoMotivo: 'Cierre de inventario' });
    montar('/venta');
    const aviso = await screen.findByRole('alert');
    expect(within(aviso).getByText('Estación bloqueada: Cierre de inventario')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Abrir caja' })).toBeDisabled();
  });

  it('la caché del panel es de la sesión: al salir se vacía', async () => {
    ventaLista();
    const { raiz } = montar('/venta');
    await screen.findByText('Caja #128 · abierta a las 06:00');
    expect(raiz.consultas.getQueryData(['terminal', 'panel'])).toBeDefined();
    servidor.use(http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })));
    await userEvent.setup().click(screen.getByRole('button', { name: 'Salir' }));
    await waitFor(() => expect(raiz.consultas.getQueryData(['terminal', 'panel'])).toBeUndefined());
  });

  it('I2d: si una venta quedó sin resolver al recargar, avisa que revise las últimas ventas hasta que el operador lo cierre', async () => {
    sessionStorage.setItem('grifo-venta-pendiente', '1');
    ventaLista();
    montar('/venta');
    expect(await screen.findByText('Una venta quedó por confirmar al recargar. Revisa “Últimas ventas del turno” antes de cobrar de nuevo.')).toBeInTheDocument();
    // Sigue ahí aunque el operador trabaje: hasta que lo cierre.
    await userEvent.setup().click(screen.getByRole('button', { name: 'Entendido' }));
    expect(screen.queryByText(/Una venta quedó por confirmar al recargar/)).not.toBeInTheDocument();
    expect(sessionStorage.getItem('grifo-venta-pendiente')).toBeNull();
  });

  it('I2d: sin marca no hay aviso de recarga', async () => {
    sessionStorage.clear();
    ventaLista();
    montar('/venta');
    await screen.findByText('Caja #128 · abierta a las 06:00');
    expect(screen.queryByText(/Una venta quedó por confirmar al recargar/)).not.toBeInTheDocument();
  });
});
