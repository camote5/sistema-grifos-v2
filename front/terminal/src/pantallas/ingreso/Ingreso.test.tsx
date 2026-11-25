import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { BASE, EQUIPO, equipoActivado, escribirPin, montar, respuestaDeOperador, sinSesion } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

describe('Ingreso', () => {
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
    const { enrutador } = montar('/');
    const usuaria = await escribirPin('2580');
    await usuaria.click(screen.getByRole('button', { name: 'Ingresar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/venta'));
    expect(cuerpos).toEqual([{ usuarioId: 7, pin: '2580' }]);
    expect(await screen.findByText('Hola, Rosa Paz')).toBeInTheDocument();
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
    servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeOperador('ACTIVA')));
    const { enrutador } = montar('/');
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/venta'));
    expect(await screen.findByText('Hola, Rosa Paz')).toBeInTheDocument();
  });
});
