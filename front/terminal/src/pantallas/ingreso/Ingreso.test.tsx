import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { onlineManager } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { BASE, EQUIPO, equipoActivado, escribirPin, montar, panelDeTerminal, respuestaDeOperador, sinSesion } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

const NO_ACTIVA = 'Este equipo no es una terminal activa; pide al administrador que lo active';
const respuestaNoActiva = () => HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: NO_ACTIVA }, { status: 403 });

describe('Ingreso', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    onlineManager.setOnline(true);
  });

  it('muestra los datos del equipo y quién atiende', async () => {
    equipoActivado();
    sinSesion();
    montar('/');
    expect(await screen.findByRole('heading', { level: 1, name: 'Terminal T-03' })).toBeInTheDocument();
    expect(screen.getByText('Equipo activado')).toBeInTheDocument();
    expect(screen.getByText('Isla 3 · Estación E01')).toBeInTheDocument();
    expect(screen.getByText('Turno')).toBeInTheDocument();
    expect(screen.getByText('Noche · 22:00–06:00')).toBeInTheDocument();
    expect(screen.getByText('1, 2, 3 y 4')).toBeInTheDocument();
    expect(screen.getByText('Conexión')).toBeInTheDocument();
    expect(screen.getByText(/La credencial del equipo vive en una cookie protegida/)).toBeInTheDocument();
    expect(await screen.findByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Rosa Paz/ })).toHaveAttribute('aria-pressed', 'false');
  });

  it('sin turno en este momento dice «Sin turno»', async () => {
    equipoActivado();
    servidor.use(http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => HttpResponse.json({ ...EQUIPO, turno: null })));
    sinSesion();
    montar('/');
    expect(await screen.findByText('Sin turno')).toBeInTheDocument();
  });

  it('menos de 4 dígitos no se envía; con 4 se habilita «Ingresar»', async () => {
    equipoActivado();
    sinSesion();
    let envios = 0;
    servidor.use(http.post(`${BASE}/api/v1/auth/login-pin`, () => (envios++, respuestaDeOperador('ACTIVA'))));
    montar('/');
    const usuaria = await escribirPin('258');
    expect(screen.getByRole('heading', { level: 2, name: 'PIN de Rosa Paz' })).toBeInTheDocument();
    expect(screen.getByText('De 4 a 6 dígitos.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Ingresar' })).toBeDisabled();
    await usuaria.click(screen.getByRole('button', { name: '0' }));
    expect(screen.getByRole('button', { name: 'Ingresar' })).toBeEnabled();
    expect(envios).toBe(0);
  });

  it('el séptimo dígito se ignora', async () => {
    equipoActivado();
    sinSesion();
    montar('/');
    await escribirPin('1234567');
    expect(screen.getByText('6 de 6 dígitos escritos')).toBeInTheDocument();
  });

  it('«Borrar un dígito» y «Borrar todo» quitan dígitos', async () => {
    equipoActivado();
    sinSesion();
    montar('/');
    const usuaria = await escribirPin('1234');
    await usuaria.click(screen.getByRole('button', { name: 'Borrar un dígito' }));
    expect(screen.getByText('3 de 6 dígitos escritos')).toBeInTheDocument();
    await usuaria.click(screen.getByRole('button', { name: 'Borrar todo' }));
    expect(screen.getByText('0 de 6 dígitos escritos')).toBeInTheDocument();
  });

  it('cambiar de operador borra el PIN', async () => {
    equipoActivado();
    sinSesion();
    montar('/');
    const usuaria = await escribirPin('1234');
    await usuaria.click(screen.getByRole('button', { name: /Luis Vega/ }));
    expect(screen.getByText('0 de 6 dígitos escritos')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Luis Vega/ })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('heading', { level: 2, name: 'PIN de Luis Vega' })).toBeInTheDocument();
  });

  it('el teclado físico escribe y borra dígitos', async () => {
    equipoActivado();
    sinSesion();
    montar('/');
    const usuaria = await escribirPin('');
    await usuaria.keyboard('2580');
    expect(screen.getByText('4 de 6 dígitos escritos')).toBeInTheDocument();
    await usuaria.keyboard('{Backspace}');
    expect(screen.getByText('3 de 6 dígitos escritos')).toBeInTheDocument();
    await usuaria.keyboard('{Escape}');
    expect(screen.getByText('0 de 6 dígitos escritos')).toBeInTheDocument();
  });

  it('un PIN aprobado de entrada lleva a la venta', async () => {
    equipoActivado();
    sinSesion();
    const cuerpos: unknown[] = [];
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, async ({ request }) => {
        cuerpos.push(await request.json());
        return respuestaDeOperador('ACTIVA');
      }),
    );
    panelDeTerminal();
    servidor.use(http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })));
    const { enrutador } = montar('/');
    const usuaria = await escribirPin('2580');
    await usuaria.click(screen.getByRole('button', { name: 'Ingresar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/venta'));
    expect(cuerpos).toEqual([{ usuarioId: 7, pin: '2580' }]);
    expect(await screen.findByText('Terminal T-03 · Isla 3')).toBeInTheDocument();
  });

  it('un ingreso pendiente lleva a la espera', async () => {
    equipoActivado();
    sinSesion();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () => respuestaDeOperador('PENDIENTE')),
      http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    );
    const { enrutador } = montar('/');
    const usuaria = await escribirPin('2580');
    await usuaria.click(screen.getByRole('button', { name: 'Ingresar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/espera'));
  });

  it('un PIN incorrecto muestra el mensaje de la API y borra el PIN', async () => {
    equipoActivado();
    sinSesion();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () =>
        HttpResponse.json({ title: 'No autorizado', status: 401, detail: 'PIN incorrecto; te quedan 4 intentos' }, { status: 401 }),
      ),
    );
    montar('/');
    const usuaria = await escribirPin('1111');
    await usuaria.click(screen.getByRole('button', { name: 'Ingresar' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('PIN incorrecto; te quedan 4 intentos');
    expect(screen.getByText('0 de 6 dígitos escritos')).toBeInTheDocument();
  });

  it('un PIN bloqueado o una cuenta ya en otra terminal muestran el mensaje de la API', async () => {
    equipoActivado();
    sinSesion();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () =>
        HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: 'PIN bloqueado por 15 minutos tras varios intentos fallidos' }, { status: 403 }),
      ),
    );
    const { enrutador } = montar('/');
    const usuaria = await escribirPin('1111');
    await usuaria.click(screen.getByRole('button', { name: 'Ingresar' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('PIN bloqueado por 15 minutos');
    // El equipo sigue activo: no se va a /activar.
    expect(enrutador.state.location.pathname).toBe('/');
  });

  it('si el equipo ya no es una terminal activa (403) vuelve a pedir el equipo y lleva a /activar', async () => {
    equipoActivado();
    sinSesion();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () => {
        servidor.use(
          http.post(`${BASE}/api/v1/auth/terminal/equipo`, () =>
            HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: 'Este equipo no es una terminal activa; pide al administrador que lo active' }, { status: 403 }),
          ),
        );
        return HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: 'Este equipo no es una terminal activa; pide al administrador que lo active' }, { status: 403 });
      }),
    );
    const { enrutador } = montar('/');
    const usuaria = await escribirPin('2580');
    await usuaria.click(screen.getByRole('button', { name: 'Ingresar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/activar'));
    // I1: el mensaje de la API llega a la activación y se ve ahí (role=alert), sin quedarse en el historial (M3).
    expect(await screen.findByRole('alert')).toHaveTextContent(NO_ACTIVA);
    expect(enrutador.state.location.state).toBeNull();
  });

  it('abrir la app con el equipo ya desvinculado (403) explica en /activar por qué', async () => {
    servidor.use(http.post(`${BASE}/api/v1/auth/terminal/equipo`, respuestaNoActiva));
    sinSesion();
    const { enrutador } = montar('/');
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/activar'));
    expect(await screen.findByRole('alert')).toHaveTextContent(NO_ACTIVA);
    expect(screen.getByText(/dejó de estar activado/)).toBeInTheDocument();
  });

  it('un equipo nuevo (400) llega a /activar sin aviso de equipo desvinculado', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => HttpResponse.json({ title: 'Datos inválidos', status: 400 }, { status: 400 })),
    );
    sinSesion();
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Activar este equipo' });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.queryByText(/dejó de estar activado/)).not.toBeInTheDocument();
  });

  it('M2: un 403 de la lista de operadores no repite la consulta del equipo en bucle', async () => {
    let consultasDelEquipo = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => {
        consultasDelEquipo += 1;
        return HttpResponse.json(EQUIPO);
      }),
      http.post(`${BASE}/api/v1/auth/terminal/operadores`, respuestaNoActiva),
    );
    sinSesion();
    montar('/');
    await screen.findByRole('alert');
    await new Promise((listo) => setTimeout(listo, 400));
    // Una al abrir y una al invalidar tras el 403: no una por cada render.
    expect(consultasDelEquipo).toBeLessThanOrEqual(3);
  });

  it('M3: el aviso de la navegación se ve, no queda en el historial y se oculta al elegir otro operador', async () => {
    equipoActivado();
    sinSesion();
    const { enrutador } = montar('/');
    await screen.findByRole('heading', { level: 2, name: '¿Quién atiende?' });
    await enrutador.navigate('/', { state: { aviso: 'El administrador rechazó tu ingreso: no estás programado' } });
    expect(await screen.findByText('El administrador rechazó tu ingreso: no estás programado')).toHaveAttribute('role', 'status');
    await waitFor(() => expect(enrutador.state.location.state).toBeNull());
    await userEvent.setup().click(screen.getByRole('button', { name: /Luis Vega/ }));
    expect(screen.queryByText('El administrador rechazó tu ingreso: no estás programado')).not.toBeInTheDocument();
  });

  it('M6: «Conexión» dice «En línea» con el equipo consultado y «Sin conexión» si el navegador está sin red', async () => {
    equipoActivado();
    sinSesion();
    montar('/');
    expect(await screen.findByText('En línea')).toBeInTheDocument();
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false);
    act(() => {
      window.dispatchEvent(new Event('offline'));
    });
    expect(await screen.findByText('Sin conexión')).toBeInTheDocument();
    // TanStack Query también escucha online/offline: se vuelve a poner en línea para no contagiar a otras pruebas.
    vi.restoreAllMocks();
    act(() => {
      window.dispatchEvent(new Event('online'));
    });
    expect(await screen.findByText('En línea')).toBeInTheDocument();
  });

  it('la terminal abre sin red y lo dice («Sin conexión…») en vez de quedarse cargando', async () => {
    equipoActivado();
    sinSesion();
    onlineManager.setOnline(false);
    montar('/');
    expect(await screen.findByRole('status')).toHaveTextContent('Sin conexión; revisa la red. Esta pantalla sigue sola cuando vuelva.');
    expect(screen.queryByText('Cargando…')).not.toBeInTheDocument();
    // Al volver la red, sigue sola con el equipo y sus operadores.
    act(() => onlineManager.setOnline(true));
    expect(await screen.findByRole('heading', { level: 1, name: 'Terminal T-03' })).toBeInTheDocument();
  });

  it('si la terminal se abre sin red y la consulta del equipo falla, dice «Sin conexión» en vez de «Cargando…»', async () => {
    servidor.use(http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => HttpResponse.error()));
    sinSesion();
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false);
    montar('/');
    // De inmediato, sin esperar los reintentos: «Sin conexión», no «Cargando…».
    expect(await screen.findByRole('status')).toHaveTextContent('Sin conexión; revisa la red.');
    expect(screen.queryByText('Cargando…')).not.toBeInTheDocument();
  });

  it('un equipo sin activar lleva a /activar', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => HttpResponse.json({ title: 'Datos inválidos', status: 400 }, { status: 400 })),
    );
    sinSesion();
    const { enrutador } = montar('/');
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/activar'));
  });

  it('entrar con usuario y contraseña manda desdeTerminal', async () => {
    equipoActivado();
    sinSesion();
    const cuerpos: unknown[] = [];
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, async ({ request }) => {
        cuerpos.push(await request.json());
        return respuestaDeOperador('ACTIVA');
      }),
    );
    const { enrutador } = montar('/');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: 'Entrar con usuario y contraseña' }));
    const formulario = screen.getByRole('form', { name: 'Entrar con usuario y contraseña' });
    await usuaria.type(within(formulario).getByLabelText('Usuario'), 'rosa');
    await usuaria.type(within(formulario).getByLabelText('Contraseña'), 'clave-segura');
    await usuaria.click(within(formulario).getByRole('button', { name: 'Ingresar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/venta'));
    expect(cuerpos).toEqual([{ username: 'rosa', password: 'clave-segura', desdeTerminal: true }]);
  });

  it('con una sesión que se restaura abre la venta', async () => {
    equipoActivado();
    panelDeTerminal();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeOperador('ACTIVA')),
      http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    );
    const { enrutador } = montar('/');
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/venta'));
    expect(await screen.findByText('Terminal T-03 · Isla 3')).toBeInTheDocument();
  });

  describe('al abrir la terminal sin red', () => {
    afterEach(() => vi.useRealTimers());

    it('un error de red reintenta solo 3 veces con espera creciente y luego ofrece «Reintentar»', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      let pedidos = 0;
      sinSesion();
      servidor.use(
        http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => {
          pedidos += 1;
          return HttpResponse.error();
        }),
      );
      montar('/');
      await waitFor(() => expect(pedidos).toBe(1));
      expect(screen.queryByRole('button', { name: 'Reintentar' })).not.toBeInTheDocument();
      await act(() => vi.advanceTimersByTimeAsync(1_000));
      await waitFor(() => expect(pedidos).toBe(2));
      await act(() => vi.advanceTimersByTimeAsync(2_000));
      await waitFor(() => expect(pedidos).toBe(3));
      await act(() => vi.advanceTimersByTimeAsync(4_000));
      await waitFor(() => expect(pedidos).toBe(4));
      expect(await screen.findByRole('button', { name: 'Reintentar' })).toBeInTheDocument();
      await act(() => vi.advanceTimersByTimeAsync(60_000));
      expect(pedidos).toBe(4);
    });

    it('un 503 también se reintenta y, si la red vuelve, abre el ingreso sin tocar nada', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      let pedidos = 0;
      sinSesion();
      equipoActivado();
      servidor.use(
        http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => {
          pedidos += 1;
          return pedidos === 1 ? new HttpResponse(null, { status: 503 }) : HttpResponse.json(EQUIPO);
        }),
      );
      montar('/');
      await waitFor(() => expect(pedidos).toBe(1));
      await act(() => vi.advanceTimersByTimeAsync(1_000));
      expect(await screen.findByRole('heading', { level: 1, name: 'Terminal T-03' })).toBeInTheDocument();
      expect(pedidos).toBe(2);
    });

    it('un 403 no se reintenta: lleva a /activar', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      let pedidos = 0;
      sinSesion();
      servidor.use(
        http.post(`${BASE}/api/v1/auth/terminal/equipo`, () => {
          pedidos += 1;
          return respuestaNoActiva();
        }),
      );
      const { enrutador } = montar('/');
      await waitFor(() => expect(enrutador.state.location.pathname).toBe('/activar'));
      const alLlegar = pedidos;
      await act(() => vi.advanceTimersByTimeAsync(10_000));
      expect(pedidos).toBe(alLlegar);
      expect(pedidos).toBeLessThanOrEqual(2);
    });
  });
});
