import { screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, FuenteFalsa, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const T1 = {
  id: 11,
  estacionId: 1,
  estacionCodigo: 'E1',
  islaId: 1,
  islaCodigo: 'I-01',
  codigo: 'T-01',
  nombre: 'Terminal 1',
  numero: 1,
  activada: true,
  activadaEn: '2026-11-20T14:00:00Z',
  activo: true,
  ocupante: { sesionId: 90, usuarioId: 5, username: 'rosa', nombre: 'Rosa Díaz', desde: '2026-11-23T13:00:00Z', pendiente: false },
};
const T2 = {
  id: 12,
  estacionId: 1,
  estacionCodigo: 'E1',
  islaId: 1,
  islaCodigo: 'I-01',
  codigo: 'T-02',
  nombre: 'Terminal 2',
  numero: 2,
  activada: true,
  activadaEn: '2026-11-20T14:00:00Z',
  activo: true,
  ocupante: { sesionId: 91, usuarioId: 6, username: 'jorge', nombre: 'Jorge Huamán', desde: '2026-11-23T13:30:00Z', pendiente: true },
};
const T3 = { id: 13, estacionId: 1, estacionCodigo: 'E1', codigo: 'T-OF', nombre: 'Oficina', activada: false, activo: true };
const T4 = { id: 14, estacionId: 1, estacionCodigo: 'E1', islaCodigo: 'I-02', codigo: 'T-03', nombre: 'Terminal 3', numero: 1, activada: false, activo: false };

function preparar(rol = 'ADMIN', terminales: unknown[] = [T2, T4, T1, T3], enVivo = false) {
  const pedidos: URLSearchParams[] = [];
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () =>
      enVivo ? HttpResponse.json({ ticket: 't' }) : new HttpResponse(null, { status: 503 }),
    ),
    http.get(`${BASE}/api/v1/terminales`, ({ request }) => {
      pedidos.push(new URL(request.url).searchParams);
      return HttpResponse.json(terminales);
    }),
  );
  return pedidos;
}

describe('Terminales', () => {
  beforeEach(() => {
    fingirPantalla(true);
    FuenteFalsa.todas = [];
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('agrupa por isla, ordena por número y muestra estado y ocupante, con «Por aprobar» si el ingreso espera', async () => {
    const pedidos = preparar();
    montar('/terminales');
    const isla1 = await screen.findByRole('region', { name: 'Isla I-01' });
    expect(within(isla1).getAllByRole('link').map((a) => within(a).getByText(/^T-0/).textContent)).toEqual(['T-01', 'T-02']);

    const t1 = within(isla1).getByRole('link', { name: /T-01/ });
    expect(t1).toHaveAttribute('href', '/terminales/11');
    expect(within(t1).getByText('Activada')).toBeInTheDocument();
    expect(t1).toHaveTextContent('Trabajando: Rosa Díaz desde');

    const t2 = within(isla1).getByRole('link', { name: /T-02/ });
    expect(within(t2).getByText('Por aprobar')).toBeInTheDocument();
    expect(t2).toHaveTextContent('Ingreso de Jorge Huamán');

    const t4 = within(screen.getByRole('region', { name: 'Isla I-02' })).getByRole('link', { name: /T-03/ });
    expect(within(t4).getByText('Inactiva')).toBeInTheDocument();
    const sinIsla = within(screen.getByRole('region', { name: 'Isla Sin isla' })).getByRole('link', { name: /T-OF/ });
    expect(within(sinIsla).getByText('Sin activar')).toBeInTheDocument();
    expect(sinIsla).toHaveTextContent('Sin equipo vinculado');
    expect(pedidos[0]!.get('estacionId')).toBe('1');
    // Los grupos del menú: el enlace de la sección actual.
    expect(screen.getByRole('link', { name: 'Terminales' })).toHaveAttribute('aria-current', 'page');
  });

  it('el DUENO ve las terminales', async () => {
    preparar('DUENO', [T1]);
    montar('/terminales');
    expect(await screen.findByRole('link', { name: /T-01/ })).toBeInTheDocument();
  });

  it('sin terminales avisa que la estación aún no tiene', async () => {
    preparar('ADMIN', []);
    montar('/terminales');
    expect(await screen.findByText('Esta estación aún no tiene terminales.')).toBeInTheDocument();
  });

  it('un error de la API se muestra y «Reintentar» vuelve a pedir', async () => {
    estacionesVacias();
    catalogoDeEstaciones();
    let n = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
      http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
      http.get(`${BASE}/api/v1/terminales`, () => {
        n += 1;
        return n <= 2
          ? HttpResponse.json({ title: 'Error', detail: 'La base de datos no responde' }, { status: 500 })
          : HttpResponse.json([T1]);
      }),
    );
    montar('/terminales');
    // Un 5xx se reintenta una vez (1 s) antes de mostrarse.
    expect(await screen.findByRole('alert', {}, { timeout: 4000 })).toHaveTextContent('La base de datos no responde');
    screen.getByRole('button', { name: 'Reintentar' }).click();
    expect(await screen.findByRole('link', { name: /T-01/ })).toBeInTheDocument();
  });

  it('el aviso «pendientes» vuelve a pedir la lista y refleja el ingreso resuelto', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const pedidos = preparar('ADMIN', [T2], true);
    montar('/terminales');
    expect(await screen.findByText('Por aprobar')).toBeInTheDocument();
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open');
    await screen.findByText('En vivo');
    const antes = pedidos.length;

    // Otro administrador aprobó el ingreso: la lista ya lo trae como «trabajando».
    servidor.use(
      http.get(`${BASE}/api/v1/terminales`, ({ request }) => {
        pedidos.push(new URL(request.url).searchParams);
        return HttpResponse.json([{ ...T2, ocupante: { ...T2.ocupante, pendiente: false } }]);
      }),
    );
    // La puesta al día de `open` abrió la ventana de 5 s: se adelanta el reloj para ver el aviso de inmediato.
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 6000 });
    FuenteFalsa.todas[0]!.emitir('pendientes');
    await waitFor(() => expect(pedidos.length).toBeGreaterThan(antes));
    expect(await screen.findByText(/Trabajando:/)).toHaveTextContent('Jorge Huamán');
    expect(screen.queryByText('Por aprobar')).not.toBeInTheDocument();
  });
});
