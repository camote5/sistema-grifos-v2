import { act, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, FuenteFalsa, equipoActivado, escribirPin, montar, panelDeTerminal, respuestaDeOperador, sinSesion } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

const SESION_ABIERTA = 'Tu cuenta ya tiene una sesión abierta en la terminal 02. Ciérrala o pide al administrador que la libere.';
const PERDIDO = 'Tu ingreso pendiente se perdió al recargar; vuelve a ingresar con tu PIN';

/** Ingresa con el PIN y deja la terminal en la espera. `sse`: hay aviso en vivo; si no, el ticket falla (respaldo). */
async function esperar(sse: boolean, relojFalso = false) {
  // Los temporizadores de la pantalla se crean al montarla: el reloj falso se instala antes.
  if (relojFalso) vi.useFakeTimers({ shouldAdvanceTime: true });
  equipoActivado();
  sinSesion();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/login-pin`, () => respuestaDeOperador('PENDIENTE', 'pendiente-1')),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () =>
      sse ? HttpResponse.json({ ticket: 'tk' }) : new HttpResponse(null, { status: 503 }),
    ),
  );
  const montada = montar('/');
  const usuaria = await escribirPin('2580');
  await usuaria.click(screen.getByRole('button', { name: 'Ingresar' }));
  await screen.findByRole('heading', { name: 'Tu ingreso está en proceso de aprobación' });
  return { ...montada, usuaria };
}

describe('Espera', () => {
  beforeEach(() => {
    FuenteFalsa.todas = [];
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('muestra el texto de la espera, el contador y «Cancelar e ingresar con otra cuenta»', async () => {
    await esperar(false);
    expect(screen.getByText(/Apenas apruebe, esta pantalla se abre sola en la venta/)).toBeInTheDocument();
    expect(await screen.findByText(/Comprobando cada 30 s · 00:0\d/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Cancelar e ingresar con otra cuenta' })).toBeInTheDocument();
  });

  it('con el aviso en vivo conectado dice «Esperando aviso en vivo»', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    await esperar(true);
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    act(() => FuenteFalsa.todas[0]!.emitir('open'));
    expect(await screen.findByText(/Esperando aviso en vivo · 00:0\d/)).toBeInTheDocument();
  });

  it('al recibir «aprobada» por el aviso en vivo pasa a la venta sin recargar', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const { enrutador } = await esperar(true);
    servidor.use(http.post(`${BASE}/api/v1/auth/renovar`, () => respuestaDeOperador('ACTIVA', 'trabajo-1')));
    panelDeTerminal();
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    act(() => FuenteFalsa.todas[0]!.emitir('open'));
    act(() => FuenteFalsa.todas[0]!.emitir('aprobada'));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/venta'));
    expect(await screen.findByText('Terminal T-03 · Isla 3')).toBeInTheDocument();
  });

  it('sin aviso en vivo, el respaldo de 30 s confirma y pasa a la venta', async () => {
    const { enrutador } = await esperar(false, true);
    let consultas = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar`, () => {
        consultas += 1;
        return consultas < 2
          ? HttpResponse.json({ title: 'Regla de negocio', status: 422, detail: 'Tu ingreso aún espera la aprobación del administrador' }, { status: 422 })
          : respuestaDeOperador('ACTIVA', 'trabajo-1');
      }),
    );
    await vi.advanceTimersByTimeAsync(29_000);
    expect(consultas).toBe(0);
    await vi.advanceTimersByTimeAsync(1_500);
    await waitFor(() => expect(consultas).toBe(1));
    expect(enrutador.state.location.pathname).toBe('/espera');
    await vi.advanceTimersByTimeAsync(30_000);
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/venta'));
  });

  it('un aviso «rechazada» (y el 403 de la API) vuelve al ingreso con el motivo', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const { enrutador } = await esperar(true);
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar`, () =>
        HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: 'El administrador rechazó tu ingreso: no estás programado' }, { status: 403 }),
      ),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    act(() => FuenteFalsa.todas[0]!.emitir('rechazada'));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
    expect(await screen.findByText('El administrador rechazó tu ingreso: no estás programado')).toHaveAttribute('role', 'status');
    expect(screen.getByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeInTheDocument();
  });

  it('«Cancelar e ingresar con otra cuenta» cierra el ingreso pendiente y vuelve al PIN sin mensaje de recarga', async () => {
    const { enrutador, usuaria } = await esperar(false);
    let autorizacion: string | null = null;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/salir`, ({ request }) => {
        autorizacion = request.headers.get('Authorization');
        return new HttpResponse(null, { status: 204 });
      }),
    );
    await usuaria.click(screen.getByRole('button', { name: 'Cancelar e ingresar con otra cuenta' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
    expect(autorizacion).toBe('Bearer pendiente-1');
    expect(await screen.findByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeInTheDocument();
    expect(screen.queryByText(PERDIDO)).not.toBeInTheDocument();
  });

  it('recargar en /espera (el token pendiente se perdió) vuelve al PIN con un mensaje claro', async () => {
    equipoActivado();
    sinSesion();
    const { enrutador } = montar('/espera');
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
    expect(await screen.findByText(PERDIDO)).toHaveAttribute('role', 'status');
    expect(screen.getByRole('heading', { level: 2, name: '¿Quién atiende?' })).toBeInTheDocument();
  });

  it('un nuevo ingreso del mismo operador muestra el mensaje de la API, no un error genérico', async () => {
    equipoActivado();
    sinSesion();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () =>
        HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: SESION_ABIERTA }, { status: 403 }),
      ),
    );
    const { enrutador } = montar('/espera');
    await screen.findByRole('heading', { level: 2, name: '¿Quién atiende?' });
    const usuaria = await escribirPin('2580');
    await usuaria.click(screen.getByRole('button', { name: 'Ingresar' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(SESION_ABIERTA);
    // Un 403 vuelve a preguntar por el equipo; sigue activo, así que no se va a /activar.
    expect(enrutador.state.location.pathname).toBe('/');
  });
});
