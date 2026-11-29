import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { BASE, CAJA, JORNADA, PANEL, equipoActivado, jornadaActual, montar, respuestaDeOperador, sinSesion, ventaLista } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

const SIN_CAJA = { ...PANEL, caja: null };

describe('Venta · cabecera y caja', () => {
  it('al recargar con la cookie de la terminal la sesión se restaura y abre aquí', async () => {
    ventaLista();
    montar('/venta');
    expect(await screen.findByText('Rosa Paz')).toBeInTheDocument();
    expect(screen.getByText('Terminal T-03 · Isla 3')).toBeInTheDocument();
    expect(screen.getByText('Estación E01')).toBeInTheDocument();
    // en la terminal siempre es un operador: no se rotula
    expect(screen.queryByText('Operador')).not.toBeInTheDocument();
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

  it('la cabecera muestra la jornada con su contador y el turno', async () => {
    ventaLista();
    montar('/venta');
    expect(await screen.findByText('03:42:10')).toBeInTheDocument();
    expect(screen.getByText('turno hasta las 14:00')).toBeInTheDocument();
  });

  it('sin jornada (404) no hay barra ni «Cerrar turno»', async () => {
    ventaLista();
    jornadaActual(null);
    montar('/venta');
    await screen.findByText('Caja #128 · abierta a las 06:00');
    expect(screen.queryByText('Jornada')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cerrar turno' })).not.toBeInTheDocument();
  });
});

describe('Venta · cerrar turno y salir sin conexión', () => {
  const SIN_CAJA_ABIERTA = { ...PANEL, caja: null };

  it('«Cerrar turno» pide confirmar, cierra la jornada, sale y el ingreso dice cuánto trabajó', async () => {
    let cierres = 0;
    let salidas = 0;
    ventaLista(SIN_CAJA_ABIERTA);
    servidor.use(
      http.post(`${BASE}/api/v1/jornadas/actual/cierre`, () => {
        cierres += 1;
        return HttpResponse.json({ ...JORNADA, minutosTrabajados: 222 });
      }),
      http.post(`${BASE}/api/v1/auth/salir`, () => {
        salidas += 1;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const { enrutador, raiz } = montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: 'Cerrar turno' }));
    const dialogo = await screen.findByRole('dialog');
    expect(within(dialogo).getByText('Se cierra tu jornada y sales de la terminal')).toBeInTheDocument();
    expect(cierres).toBe(0);
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Cerrar turno' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
    expect(cierres).toBe(1);
    expect(salidas).toBe(1);
    expect(raiz.gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Turno cerrado: trabajaste 3 h 42 min' });
  });

  it('con una caja sin entregar el diálogo lo advierte y ofrece «Entregar caja» primero', async () => {
    ventaLista();
    montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: 'Cerrar turno' }));
    const dialogo = await screen.findByRole('dialog');
    expect(within(dialogo).getByText('Tu caja #128 sigue abierta: entrégala antes de cerrar el turno')).toBeInTheDocument();
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Entregar caja' }));
    expect(await screen.findByLabelText('Efectivo que entregas (S/)')).toBeInTheDocument();
    expect(screen.getByText('Efectivo esperado S/ 1,620.00')).toBeInTheDocument();
  });

  it('«Cerrar turno» sin conexión deja al operador dentro con «No se pudo cerrar el turno…» y «Reintentar»', async () => {
    let fallar = true;
    ventaLista(SIN_CAJA_ABIERTA);
    servidor.use(
      http.post(`${BASE}/api/v1/jornadas/actual/cierre`, () => (fallar ? HttpResponse.error() : HttpResponse.json(JORNADA))),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    const { enrutador } = montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: 'Cerrar turno' }));
    await usuaria.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Cerrar turno' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('No se pudo cerrar el turno; revisa la conexión y reintenta');
    expect(enrutador.state.location.pathname).toBe('/venta');
    fallar = false;
    await usuaria.click(screen.getByRole('button', { name: 'Reintentar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
  });

  it('«Salir» sin conexión: sigue dentro con «No se pudo salir…» y «Reintentar»; al volver la red sale', async () => {
    let fallar = true;
    ventaLista();
    servidor.use(http.post(`${BASE}/api/v1/auth/salir`, () => (fallar ? HttpResponse.error() : new HttpResponse(null, { status: 204 }))));
    const { enrutador, raiz } = montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: 'Salir' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('No se pudo salir; revisa la conexión y reintenta');
    expect(enrutador.state.location.pathname).toBe('/venta');
    expect(raiz.gestor.estado().tipo).toBe('activa');
    fallar = false;
    await usuaria.click(screen.getByRole('button', { name: 'Reintentar salir' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
    expect(raiz.gestor.estado().tipo).toBe('anonima');
  });
});

describe('Venta · arreglos de la revisión', () => {
  it('I2: en «No se pudo cargar la terminal», «Salir» sin conexión muestra el error y «Reintentar salir»', async () => {
    let fallar = true;
    ventaLista();
    servidor.use(
      http.get(`${BASE}/api/v1/terminales/actual`, () => new HttpResponse(null, { status: 503 })),
      http.post(`${BASE}/api/v1/auth/salir`, () => (fallar ? HttpResponse.error() : new HttpResponse(null, { status: 204 }))),
    );
    const { enrutador, raiz } = montar('/venta');
    const usuaria = userEvent.setup();
    expect(await screen.findByText('No se pudo cargar la terminal; inténtalo de nuevo.')).toBeInTheDocument();
    await usuaria.click(screen.getByRole('button', { name: 'Salir' }));
    expect(await screen.findByText('No se pudo salir; revisa la conexión y reintenta')).toBeInTheDocument();
    expect(raiz.gestor.estado().tipo).toBe('activa');
    fallar = false;
    await usuaria.click(screen.getByRole('button', { name: 'Reintentar salir' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
  });

  it.each([404, 422])('M5: reintentar «Cerrar turno» cuando la jornada ya estaba cerrada (%i) sale con «Turno cerrado» en vez de fallar', async (estado) => {
    ventaLista({ ...PANEL, caja: null });
    servidor.use(
      http.post(`${BASE}/api/v1/jornadas/actual/cierre`, () => HttpResponse.json({ title: 'x', status: estado, detail: 'No tienes una jornada abierta' }, { status: estado })),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    const { enrutador, raiz } = montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: 'Cerrar turno' }));
    await usuaria.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Cerrar turno' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
    expect(raiz.gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Turno cerrado' });
  });

  it('M5: tras el éxito del cierre el diálogo no deja pulsar otra vez mientras sale', async () => {
    let cierres = 0;
    ventaLista({ ...PANEL, caja: null });
    servidor.use(
      http.post(`${BASE}/api/v1/jornadas/actual/cierre`, () => {
        cierres += 1;
        return HttpResponse.json(JORNADA);
      }),
      http.post(`${BASE}/api/v1/auth/salir`, async () => {
        await new Promise((listo) => setTimeout(listo, 150));
        return new HttpResponse(null, { status: 204 });
      }),
    );
    montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: 'Cerrar turno' }));
    const dialogo = await screen.findByRole('dialog');
    await usuaria.click(within(dialogo).getByRole('button', { name: 'Cerrar turno' }));
    await waitFor(() => expect(cierres).toBe(1));
    await waitFor(() => expect(within(dialogo).getByRole('button', { name: 'Cerrar turno' })).toBeDisabled());
  });

  it('M6: al abrir «Entregar caja» el foco va al campo del efectivo y al abrir «Cerrar turno», a «Cancelar»', async () => {
    ventaLista();
    montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: 'Entregar caja' }));
    await waitFor(() => expect(screen.getByLabelText('Efectivo que entregas (S/)')).toHaveFocus());
    await usuaria.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Cancelar' }));
    await usuaria.click(screen.getByRole('button', { name: 'Cerrar turno' }));
    await waitFor(() => expect(within(screen.getByRole('dialog', { name: 'Cerrar turno' })).getByRole('button', { name: 'Cancelar' })).toHaveFocus());
  });
});

describe('Venta · recargar sin conexión (I1)', () => {
  it('si la sesión no se puede restaurar por la red no pide el PIN: dice «Sin conexión…» y, al reintentar, vuelve a la venta', async () => {
    let hayRed = false;
    ventaLista();
    servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => (hayRed ? respuestaDeOperador('ACTIVA') : HttpResponse.error())));
    const { enrutador, raiz } = montar('/venta');
    expect(await screen.findByText('Sin conexión; recuperando tu sesión…')).toBeInTheDocument();
    expect(raiz.gestor.estado().tipo).toBe('sin-conexion');
    expect(enrutador.state.location.pathname).toBe('/venta');
    expect(screen.queryByRole('button', { name: /Rosa Paz/ })).not.toBeInTheDocument();
    hayRed = true;
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByText('Caja #128 · abierta a las 06:00')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/venta');
  });

  it('en el ingreso tampoco pide el PIN mientras recupera la sesión', async () => {
    ventaLista();
    servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => new HttpResponse(null, { status: 503 })));
    montar('/');
    expect(await screen.findByText('Sin conexión; recuperando tu sesión…')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: '¿Quién atiende?' })).not.toBeInTheDocument();
  });
});
