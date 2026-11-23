import { screen } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { StrictMode } from 'react';
import { describe, expect, it } from 'vitest';
import { BASE, estacionesVacias, montar, respuestaDeToken, sinSesion } from './pruebas/arbol';
import { servidor } from './pruebas/preparar';

describe('App', () => {
  it('sin sesión muestra la pantalla de ingreso con GRIFO', async () => {
    sinSesion();
    montar('/');
    expect(await screen.findByRole('heading', { level: 1, name: 'GRIFO' })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Ingresar' })).toBeInTheDocument();
  });

  it('bajo StrictMode el cliente usa el gestor de la sesión: el ticket lleva el token', async () => {
    estacionesVacias();
    let autorizacion: string | null = null;
    let renovaciones = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
        renovaciones += 1;
        return respuestaDeToken();
      }),
      http.post(`${BASE}/api/v1/auth/eventos/ticket`, ({ request }) => {
        autorizacion = request.headers.get('Authorization');
        return new HttpResponse(null, { status: 503 });
      }),
    );
    montar('/', (hijo) => <StrictMode>{hijo}</StrictMode>);
    expect(await screen.findByRole('heading', { level: 1, name: 'Resumen' })).toBeInTheDocument();
    await screen.findByText('Respaldo: cada 30 s');
    expect(autorizacion).toBe('Bearer token-1');
    expect(renovaciones).toBe(1);
  });
});
