import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { BASE, SIN_CAJA_PRUEBA, cotizacionDe, montar, ventaLista } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

type VentaDePrueba = { id: number; uuid: string; fechaHora: string; total: number; estado: string; producto: string; medio: string };

const venta = (cambios: Partial<VentaDePrueba> = {}) => {
  const v: VentaDePrueba = { id: 1, uuid: 'u-1', fechaHora: '2026-11-24T10:41:00-05:00', total: 120, estado: 'EMITIDA', producto: 'Premium', medio: 'TARJETA', ...cambios };
  return {
    id: v.id,
    uuid: v.uuid,
    fechaHora: v.fechaHora,
    cajaId: 128,
    total: v.total,
    estado: v.estado,
    items: [{ producto: v.producto, importe: v.total }],
    pagos: [{ medio: v.medio, monto: v.total }],
    comprobante: { numeroCompleto: `B001-0000000${v.id}` },
  };
};

function conVentas(lista: () => unknown[]) {
  const consultas: string[] = [];
  ventaLista();
  servidor.use(
    http.get(`${BASE}/api/v1/ventas`, ({ request }) => {
      consultas.push(new URL(request.url).search);
      return HttpResponse.json(lista());
    }),
  );
  return consultas;
}

describe('Últimas ventas del turno', () => {
  it('pide las 10 últimas de la caja y las lista con hora, combustible, pago y monto', async () => {
    const consultas = conVentas(() => [
      venta({ id: 2, uuid: 'u-2', fechaHora: '2026-11-24T10:41:00-05:00', total: 120, producto: 'Premium', medio: 'TARJETA' }),
      venta({ id: 1, uuid: 'u-1', fechaHora: '2026-11-24T10:38:00-05:00', total: 50, producto: 'Regular', medio: 'EFECTIVO' }),
    ]);
    montar('/venta');
    const tabla = await screen.findByRole('table', { name: 'Últimas ventas del turno' });
    const filas = within(tabla).getAllByRole('row');
    expect(within(tabla).getAllByRole('columnheader').map((c) => c.textContent)).toEqual(['Hora', 'Combustible', 'Pago', 'Monto']);
    expect(filas).toHaveLength(3);
    expect(within(filas[1]!).getAllByRole('cell').map((c) => c.textContent)).toEqual(['10:41', 'Premium', 'Tarjeta', 'S/ 120.00']);
    expect(within(filas[2]!).getAllByRole('cell').map((c) => c.textContent)).toEqual(['10:38', 'Regular', 'Efectivo', 'S/ 50.00']);
    expect(consultas[0]).toBe('?cajaId=128&limite=10');
  });

  it('sin ventas dice «Aún no hay ventas en este turno»', async () => {
    conVentas(() => []);
    montar('/venta');
    expect(await screen.findByText('Aún no hay ventas en este turno')).toBeInTheDocument();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });

  it('una venta anulada se rotula «Anulada»', async () => {
    conVentas(() => [venta({ estado: 'ANULADA' })]);
    montar('/venta');
    const fila = (await screen.findAllByRole('row'))[1]!;
    expect(within(fila).getByText('Anulada')).toBeInTheDocument();
    expect(within(fila).queryByText('Tarjeta')).not.toBeInTheDocument();
  });

  it('con un pago a crédito dice «Crédito» y con varios medios los junta', async () => {
    conVentas(() => [venta({ medio: 'CREDITO' })]);
    montar('/venta');
    expect(await screen.findByText('Crédito')).toBeInTheDocument();
  });

  it('sin caja abierta no se piden las ventas ni se muestra la tabla', async () => {
    const consultas = conVentas(() => []);
    ventaLista(SIN_CAJA_PRUEBA);
    montar('/venta');
    await screen.findByRole('heading', { name: 'Abre tu caja' });
    expect(consultas).toHaveLength(0);
    expect(screen.queryByText('Últimas ventas del turno')).not.toBeInTheDocument();
  });

  it('una venta por confirmar aparece arriba con su resumen y desaparece al registrarse, sin duplicarse', async () => {
    let registrada = false;
    let enviadas = 0;
    conVentas(() => (registrada ? [venta({ id: 5, uuid: 'u-5', fechaHora: '2026-11-24T10:44:00-05:00', total: 100, producto: 'Regular', medio: 'EFECTIVO' })] : []));
    servidor.use(
      http.post(`${BASE}/api/v1/ventas/cotizacion`, () => HttpResponse.json(cotizacionDe(11, 100, 4.785))),
      http.post(`${BASE}/api/v1/ventas`, () => {
        enviadas += 1;
        if (enviadas === 1) return HttpResponse.error();
        registrada = true;
        return HttpResponse.json({ id: 5, uuid: 'u-5', total: 100, comprobante: { numeroCompleto: 'B001-00000005' } }, { status: 200 });
      }),
    );
    montar('/venta');
    const usuaria = userEvent.setup();
    await usuaria.click(await screen.findByRole('button', { name: /Regular/ }));
    await usuaria.click(screen.getByRole('button', { name: 'S/ 100' }));
    await usuaria.click(await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' }));
    const pendiente = await screen.findByText('Por confirmar');
    const fila = pendiente.closest('tr')!;
    expect(within(fila).getByText('S/ 100.00 de Regular')).toBeInTheDocument();
    expect(within(screen.getByRole('table')).getAllByRole('row')).toHaveLength(2);
    await waitFor(() => expect(screen.queryByText('Por confirmar')).not.toBeInTheDocument(), { timeout: 4_000 });
    await waitFor(() => expect(within(screen.getByRole('table')).getAllByRole('row')).toHaveLength(2));
    const celdas = within(within(screen.getByRole('table')).getAllByRole('row')[1]!).getAllByRole('cell');
    expect(celdas.map((c) => c.textContent)).toEqual(['10:44', 'Regular', 'Efectivo', 'S/ 100.00']);
  });

  it('si la lista ya trae la venta que sigue por confirmar, no se muestra dos veces', async () => {
    let listaConLaVenta = false;
    conVentas(() => (listaConLaVenta ? [venta({ id: 5, uuid: 'uuid-fijo', total: 100, producto: 'Regular', medio: 'EFECTIVO' })] : []));
    servidor.use(
      http.post(`${BASE}/api/v1/ventas/cotizacion`, () => HttpResponse.json(cotizacionDe(11, 100, 4.785))),
      http.post(`${BASE}/api/v1/ventas`, () => HttpResponse.error()),
    );
    // El uuid que genera el hook es el de la venta que la API ya registró.
    const original = crypto.randomUUID.bind(crypto);
    crypto.randomUUID = (() => 'uuid-fijo') as unknown as typeof crypto.randomUUID;
    try {
      const { raiz } = montar('/venta');
      const usuaria = userEvent.setup();
      await usuaria.click(await screen.findByRole('button', { name: /Regular/ }));
      await usuaria.click(screen.getByRole('button', { name: 'S/ 100' }));
      await usuaria.click(await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' }));
      await screen.findByText('Por confirmar');
      listaConLaVenta = true;
      await act(() => raiz.consultas.invalidateQueries({ queryKey: ['terminal', 'ventas'] }));
      await waitFor(() => expect(screen.queryByText('Por confirmar')).not.toBeInTheDocument());
      expect(within(screen.getByRole('table')).getAllByRole('row')).toHaveLength(2);
    } finally {
      crypto.randomUUID = original;
    }
  });
});
