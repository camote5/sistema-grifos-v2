import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { fingirPantalla } from '../pruebas/pantalla';
import { BASE, estacionesVacias, montar, respuestaDeToken } from '../pruebas/arbol';
import { servidor } from '../pruebas/preparar';

describe('Marco', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('con sesión restaurada muestra el menú y el estado de conexión; Salir vuelve al ingreso', async () => {
    fingirPantalla(true);
    estacionesVacias();
    let salidas = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
      http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
      http.post(`${BASE}/api/v1/auth/salir`, () => {
        salidas += 1;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const enrutador = montar('/');
    expect(await screen.findByRole('heading', { level: 1, name: 'Resumen' })).toBeInTheDocument();
    expect(await screen.findByText('Respaldo: cada 30 s')).toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: 'Principal' })).toHaveTextContent('Ana Quispe · Administrador');
    await userEvent.setup().click(screen.getByRole('button', { name: 'Salir' }));
    expect(await screen.findByLabelText('Usuario')).toBeInTheDocument();
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument();
    expect(salidas).toBe(1);
    expect(enrutador.state.location.pathname).toBe('/ingreso');
    expect(enrutador.state.location.search).toBe('');
  });
});
