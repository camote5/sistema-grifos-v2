import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../pruebas/arbol';
import { fingirPantalla } from '../pruebas/pantalla';
import { servidor } from '../pruebas/preparar';

const DOS = [
  { id: 1, nombre: 'Grifo Central' },
  { id: 2, nombre: 'Grifo Norte' },
];

/** Sesión de administrador, estaciones y las respuestas vacías que Resumen y Comprobantes necesitan. */
function preparar(estaciones = DOS) {
  const pedidos: URLSearchParams[] = [];
  estacionesVacias();
  catalogoDeEstaciones(estaciones);
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/comprobantes/envios`, () => HttpResponse.json({})),
    http.get(`${BASE}/api/v1/comprobantes`, ({ request }) => {
      pedidos.push(new URL(request.url).searchParams);
      return HttpResponse.json([]);
    }),
  );
  return pedidos;
}

describe('useEstacionElegida', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('con dos estaciones aparece el selector; cambiarlo pone ?estacion=2 y Comprobantes pide estacionId=2', async () => {
    const pedidos = preparar();
    const enrutador = montar('/comprobantes');
    const selector = await screen.findByLabelText('Estación');
    await waitFor(() => expect(pedidos.some((p) => p.get('estacionId') === '1')).toBe(true));

    await userEvent.setup().selectOptions(selector, 'Grifo Norte');
    expect(enrutador.state.location.search).toBe('?estacion=2');
    await waitFor(() => expect(pedidos.some((p) => p.get('estacionId') === '2')).toBe(true));
  });

  it('al navegar de Resumen a Comprobantes por el menu se conserva ?estacion=', async () => {
    preparar();
    const enrutador = montar('/?estacion=2');
    const enlace = await screen.findByRole('link', { name: 'Comprobantes' });
    expect(enlace).toHaveAttribute('href', '/comprobantes?estacion=2');
    await userEvent.setup().click(enlace);
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/comprobantes'));
    expect(enrutador.state.location.search).toBe('?estacion=2');
    expect(await screen.findByLabelText('Estación')).toHaveValue('2');
  });

  it('las demas busquedas no se arrastran por el menu', async () => {
    preparar();
    montar('/comprobantes?estacion=2&estado=RECHAZADO');
    expect(await screen.findByRole('link', { name: 'Resumen' })).toHaveAttribute('href', '/?estacion=2');
  });

  it('con una sola estacion no hay selector y se pide con su id', async () => {
    const pedidos = preparar([DOS[0]!]);
    montar('/comprobantes');
    expect(await screen.findByRole('heading', { level: 1, name: 'Comprobantes' })).toBeInTheDocument();
    await waitFor(() => expect(pedidos.some((p) => p.get('estacionId') === '1')).toBe(true));
    expect(screen.queryByLabelText('Estación')).not.toBeInTheDocument();
  });

  it('un id que no existe cae a la primera estacion', async () => {
    const pedidos = preparar();
    montar('/comprobantes?estacion=99');
    expect(await screen.findByLabelText('Estación')).toHaveValue('1');
    await waitFor(() => expect(pedidos.some((p) => p.get('estacionId') === '1')).toBe(true));
    expect(pedidos.some((p) => p.get('estacionId') === '99')).toBe(false);
  });
});
