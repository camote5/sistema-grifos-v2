import { screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, FuenteFalsa, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../pruebas/arbol';
import { fingirPantalla } from '../pruebas/pantalla';
import { servidor } from '../pruebas/preparar';

const ingreso = (id: number) => ({ sesionId: id, nombre: `Operador ${id}`, terminalCodigo: 'T-01', terminalNombre: 'Terminal 1' });
const equipo = (id: number) => ({ id, referencia: `Equipo ${id}` });

/** El servidor del contador: lo que responde cada lista se cambia desde la prueba. */
function preparar(rol = 'ADMIN', enVivo = false) {
  const estado = { ingresos: [ingreso(1), ingreso(2)] as unknown[], equipos: [equipo(7)] as unknown[], pedidos: 0 };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () =>
      enVivo ? HttpResponse.json({ ticket: 't' }) : new HttpResponse(null, { status: 503 }),
    ),
    http.get(`${BASE}/api/v1/terminales/solicitudes`, () => {
      estado.pedidos += 1;
      return HttpResponse.json(estado.ingresos);
    }),
    http.get(`${BASE}/api/v1/terminales/activaciones`, () => HttpResponse.json(estado.equipos)),
  );
  return estado;
}

const enlace = () => screen.getByRole('link', { name: /^Solicitudes de ingreso/ });

describe('Contador del menú «Solicitudes de ingreso»', () => {
  beforeEach(() => {
    fingirPantalla(true);
    FuenteFalsa.todas = [];
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('suma ingresos y equipos pendientes que dice el servidor', async () => {
    preparar();
    montar('/');
    await waitFor(() => expect(enlace()).toHaveTextContent('3 pendientes'));
  });

  it('con 0 pendientes no hay contador', async () => {
    const api = preparar();
    api.ingresos = [];
    api.equipos = [];
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    await waitFor(() => expect(api.pedidos).toBeGreaterThan(0));
    expect(enlace()).not.toHaveTextContent('pendientes');
  });

  it('el dueño no ve el enlace ni el contador y ni siquiera se piden las dos listas', async () => {
    const api = preparar('DUENO');
    let activaciones = 0;
    servidor.use(
      http.get(`${BASE}/api/v1/terminales/activaciones`, () => {
        activaciones += 1;
        return HttpResponse.json(api.equipos);
      }),
    );
    montar('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    // Con el menú ya dibujado se deja pasar el tiempo en el que una consulta indebida habría salido.
    await screen.findByText('Respaldo: cada 30 s');
    await new Promise((resolver) => setTimeout(resolver, 300));
    expect(screen.queryByRole('link', { name: /Solicitudes de ingreso/ })).not.toBeInTheDocument();
    expect(screen.queryByText(/pendientes/)).not.toBeInTheDocument();
    expect(api.pedidos).toBe(0);
    expect(activaciones).toBe(0);
  });

  it('los avisos «solicitud» y «resuelta» lo ponen al día con el número del servidor, no con +1/−1', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const api = preparar('ADMIN', true);
    montar('/');
    await waitFor(() => expect(enlace()).toHaveTextContent('3 pendientes'));
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open');
    await screen.findByText('En vivo');

    // Llegan cuatro ingresos de golpe tras un solo aviso: el contador muestra lo que dice el servidor.
    api.ingresos = [ingreso(1), ingreso(2), ingreso(3), ingreso(4), ingreso(5)];
    // La puesta al día de `open` abrió la ventana de 5 s: se adelanta el reloj para ver el aviso de inmediato.
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 6000 });
    FuenteFalsa.todas[0]!.emitir('solicitud');
    await waitFor(() => expect(enlace()).toHaveTextContent('6 pendientes'));

    // Otro administrador los atiende todos: el aviso «resuelta» lo deja en 1 (el equipo), nunca negativo.
    api.ingresos = [];
    vi.setSystemTime(Date.now() + 6000);
    FuenteFalsa.todas[0]!.emitir('resuelta');
    await waitFor(() => expect(enlace()).toHaveTextContent('1 pendientes'));
  });

  it('con la conexión caída el respaldo de 30 s lo actualiza y nunca queda fijo ni negativo', async () => {
    vi.useFakeTimers({
      toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'],
      shouldAdvanceTime: true,
    });
    const api = preparar();
    montar('/');
    await vi.waitFor(() => expect(enlace()).toHaveTextContent('3 pendientes'), { timeout: 5_000 });
    expect(await screen.findByText('Respaldo: cada 30 s')).toBeInTheDocument();

    api.ingresos = [ingreso(1), ingreso(2), ingreso(3)];
    await vi.advanceTimersByTimeAsync(31_000);
    await vi.waitFor(() => expect(enlace()).toHaveTextContent('4 pendientes'));

    api.ingresos = [];
    api.equipos = [];
    await vi.advanceTimersByTimeAsync(31_000);
    await vi.waitFor(() => expect(enlace()).not.toHaveTextContent('pendientes'));
  });
});
