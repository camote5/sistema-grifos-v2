import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { BASE, equipoActivado, montar, respuestaDeOperador, sinSesion } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

describe('Venta (marcador)', () => {
  it('al recargar con la cookie de la terminal la sesión se restaura y abre aquí', async () => {
    equipoActivado();
    servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeOperador('ACTIVA')));
    montar('/venta');
    expect(await screen.findByText('Hola, Rosa Paz')).toBeInTheDocument();
    expect(screen.getByText(/Terminal T-03/)).toBeInTheDocument();
  });

  it('sin sesión lleva al ingreso', async () => {
    equipoActivado();
    sinSesion();
    const { enrutador } = montar('/venta');
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
  });

  it('«Salir» cierra la sesión y vuelve al ingreso', async () => {
    equipoActivado();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeOperador('ACTIVA')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    const { enrutador } = montar('/venta');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Salir' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/'));
  });
});
