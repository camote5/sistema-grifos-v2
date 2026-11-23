import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const ANOMALIAS = [
  { tipo: 'SIN_CIERRE', trabajadorId: 7, trabajador: 'Luis Pérez', fecha: '2026-11-20', detalle: 'Cerrada sola a las 16:00' },
  { tipo: 'DESCANSO_CORTO', trabajadorId: 7, trabajador: 'Luis Pérez', fecha: '2026-11-21', detalle: 'Entró 6 h después de su salida' },
  { tipo: 'SESION_DOBLE', trabajador: 'Cuenta sin trabajador', fecha: '2026-11-22', detalle: 'Ingreso rechazado' },
  { tipo: 'RARA', trabajadorId: 8, trabajador: 'Rosa Díaz', fecha: '2026-11-19', detalle: 'Tipo nuevo' },
];

function preparar(rol = 'ADMIN') {
  const pedidos = { anomalias: [] as URLSearchParams[] };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/personal/anomalias`, ({ request }) => {
      pedidos.anomalias.push(new URL(request.url).searchParams);
      return HttpResponse.json(ANOMALIAS);
    }),
  );
  return pedidos;
}

describe('Anomalías', () => {
  beforeEach(() => {
    fingirPantalla(true);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-23T15:00:00Z'));
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('lista fecha, trabajador, anomalía y detalle de la quincena actual', async () => {
    const pedidos = preparar();
    montar('/anomalias');
    const tabla = within(await screen.findByRole('table', { name: 'Anomalías del personal' }));
    const cerrada = (await tabla.findByText('Cerrada sola')).closest('tr')!;
    expect(within(cerrada).getByText('20/11/2026')).toBeInTheDocument();
    expect(within(cerrada).getByRole('link', { name: 'Luis Pérez' })).toHaveAttribute('href', '/personal/trabajadores/7/ficha?desde=2026-11-16&hasta=2026-11-30');
    expect(within(cerrada).getByText('Cerrada sola a las 16:00')).toBeInTheDocument();
    expect(tabla.getByText('Descanso corto')).toBeInTheDocument();
    // Sin trabajador asociado no hay ficha a la que ir; un tipo nuevo se muestra tal cual.
    const doble = tabla.getByText('Sesión doble').closest('tr')!;
    expect(within(doble).queryByRole('link')).not.toBeInTheDocument();
    expect(within(doble).getByText('Cuenta sin trabajador')).toBeInTheDocument();
    expect(tabla.getByText('RARA')).toBeInTheDocument();
    expect(pedidos.anomalias[0]!.get('desde')).toBe('2026-11-16');
    expect(pedidos.anomalias[0]!.get('hasta')).toBe('2026-11-30');
    expect(screen.getByText(/del 16\/11\/2026 al 30\/11\/2026/)).toBeInTheDocument();
  });

  it('dos intentos rechazados del mismo trabajador el mismo día son dos filas, sin claves repetidas', async () => {
    preparar();
    servidor.use(
      http.get(`${BASE}/api/v1/personal/anomalias`, () =>
        HttpResponse.json([
          { tipo: 'SESION_DOBLE', trabajadorId: 7, trabajador: 'Luis Pérez', fecha: '2026-11-22', detalle: 'Ingreso rechazado 08:00' },
          { tipo: 'SESION_DOBLE', trabajadorId: 7, trabajador: 'Luis Pérez', fecha: '2026-11-22', detalle: 'Ingreso rechazado 08:00' },
        ]),
      ),
    );
    const error = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    montar('/anomalias');
    const tabla = within(await screen.findByRole('table', { name: 'Anomalías del personal' }));
    await waitFor(() => expect(tabla.getAllByText('Ingreso rechazado 08:00')).toHaveLength(2));
    expect(error.mock.calls.flat().join(' ')).not.toMatch(/same key|unique "key"/);
    error.mockRestore();
  });

  it('el período va en la URL y «Desde» posterior a «Hasta» avisa sin consultar', async () => {
    const pedidos = preparar();
    const enrutador = montar('/anomalias');
    await screen.findByRole('table', { name: 'Anomalías del personal' });
    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-01' } });
    fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-10' } });
    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Ver' }));
    await waitFor(() => expect(enrutador.state.location.search).toBe('?desde=2026-11-01&hasta=2026-11-10'));
    await waitFor(() => expect(pedidos.anomalias.some((p) => p.get('desde') === '2026-11-01')).toBe(true));

    const antes = pedidos.anomalias.length;
    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-20' } });
    await usuario.click(screen.getByRole('button', { name: 'Ver' }));
    expect(await screen.findByText('La fecha «Desde» no puede ser posterior a «Hasta».')).toBeInTheDocument();
    expect(pedidos.anomalias).toHaveLength(antes);
  });

  it('una URL con el período al revés no consulta', async () => {
    const pedidos = preparar();
    montar('/anomalias?desde=2026-11-20&hasta=2026-11-10');
    expect(await screen.findByText('La fecha «Desde» no puede ser posterior a «Hasta».')).toBeInTheDocument();
    expect(pedidos.anomalias).toEqual([]);
  });

  it('el DUENO no ve las anomalías ni se piden', async () => {
    const pedidos = preparar('DUENO');
    montar('/anomalias');
    expect(await screen.findByText('Solo el administrador puede ver las anomalías del personal.')).toBeInTheDocument();
    expect(pedidos.anomalias).toEqual([]);
  });

  it('el menú del administrador tiene «Programación» y «Anomalías» en «Personas»', async () => {
    preparar();
    montar('/anomalias');
    const menu = await screen.findByRole('navigation', { name: 'Principal' });
    expect(await within(menu).findByRole('link', { name: 'Anomalías' })).toHaveAttribute('aria-current', 'page');
    expect(within(menu).getByRole('link', { name: 'Programación' })).toHaveAttribute('href', '/programacion');
    expect(within(menu).getByRole('link', { name: 'Personal' })).toHaveAttribute('href', '/personal');
    expect(within(menu).getByText('Personas')).toBeInTheDocument();
  });
});
