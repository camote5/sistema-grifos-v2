import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { createMemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { ANA, BASE, respuestaDeToken } from './pruebas/arbol';
import { fingirPantalla } from './pruebas/pantalla';
import { servidor } from './pruebas/preparar';
import { crearRaiz } from './raiz';
import { crearRutas } from './rutas';

describe('crearRaiz', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('al salir vacía la caché y el siguiente usuario vuelve a pedir el monitoreo', async () => {
    fingirPantalla(true);
    let pedidos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
      http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
      http.post(`${BASE}/api/v1/auth/login`, () =>
        HttpResponse.json({
          token: 'token-2',
          tipo: 'Bearer',
          expiraEnSegundos: 900,
          usuario: { ...ANA, id: 2, username: 'beto', nombre: 'Beto', rol: 'DUENO' },
          terminal: null,
        }),
      ),
      http.get(`${BASE}/api/v1/monitoreo/estaciones`, () => {
        pedidos += 1;
        return HttpResponse.json([]);
      }),
    );
    const enrutador = createMemoryRouter(crearRutas(), { initialEntries: ['/'] });
    const raiz = crearRaiz({ base: BASE, enrutador });
    render(<App raiz={raiz} />);
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    expect(raiz.consultas.getQueryCache().getAll().length).toBeGreaterThan(0);
    const antes = pedidos;

    await userEvent.setup().click(screen.getByRole('button', { name: 'Salir' }));
    await screen.findByLabelText('Usuario');
    expect(raiz.consultas.getQueryCache().getAll()).toHaveLength(0);

    await raiz.gestor.iniciar('beto', 'clave');
    await enrutador.navigate('/');
    await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    await vi.waitFor(() => expect(pedidos).toBeGreaterThan(antes));
  });
});
