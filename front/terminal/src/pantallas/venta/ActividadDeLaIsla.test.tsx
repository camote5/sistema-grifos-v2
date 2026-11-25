import { screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { PANEL, montar, ventaLista } from '../../pruebas/arbol';

const SURTIDORES = [
  {
    surtidorId: 1,
    codigo: 'S1',
    isla: 'I-03',
    estado: 'DISPONIBLE',
    mangueras: [
      { mangueraId: 11, numero: 1, producto: 'Regular', precio: 20.9, activa: true, codigo: 'M-1-3' },
      { mangueraId: 12, numero: 2, producto: 'Premium', precio: 24, activa: true, codigo: 'M-2-3' },
      { mangueraId: 13, numero: 9, producto: 'Diésel', precio: 19, activa: false, codigo: 'M-9-3' },
    ],
    ultimoDespacho: { fechaHora: '2026-11-24T10:41:00-05:00', producto: 'Regular', galones: 4.785, monto: 100, unidad: 'GAL' },
  },
  {
    surtidorId: 2,
    codigo: 'S2',
    isla: 'I-03',
    estado: 'FUERA_DE_SERVICIO',
    mangueras: [{ mangueraId: 31, numero: 3, producto: 'GLP', precio: 7, activa: true, codigo: 'M-3-3' }],
    ultimoDespacho: null,
  },
];

describe('ActividadDeLaIsla', () => {
  it('una fila por surtidor: estado con texto, mangueras activas y último despacho', async () => {
    ventaLista({ ...PANEL, surtidores: SURTIDORES });
    montar('/venta');
    const region = await screen.findByRole('region', { name: 'Actividad de la isla' });
    const filas = within(region).getAllByRole('listitem');
    expect(filas).toHaveLength(2);
    expect(within(filas[0]!).getByText('S1')).toBeInTheDocument();
    expect(within(filas[0]!).getByText('Disponible')).toBeInTheDocument();
    expect(within(filas[0]!).getByText('M1 · Regular')).toBeInTheDocument();
    expect(within(filas[0]!).getByText('M2 · Premium')).toBeInTheDocument();
    expect(within(filas[0]!).queryByText(/Diésel/)).not.toBeInTheDocument();
    expect(within(filas[0]!).getByText('10:41 · Regular · 4.785 gal · S/ 100.00')).toBeInTheDocument();
  });

  it('fuera de servicio lo dice con texto y sin despachos lo dice', async () => {
    ventaLista({ ...PANEL, surtidores: SURTIDORES });
    montar('/venta');
    const region = await screen.findByRole('region', { name: 'Actividad de la isla' });
    const fila = within(region).getAllByRole('listitem')[1]!;
    expect(within(fila).getByText('Fuera de servicio')).toBeInTheDocument();
    expect(within(fila).getByText('Sin despachos hoy')).toBeInTheDocument();
  });

  it('sin conexión en vivo rotula el respaldo de 30 s', async () => {
    ventaLista({ ...PANEL, surtidores: SURTIDORES });
    montar('/venta');
    const region = await screen.findByRole('region', { name: 'Actividad de la isla' });
    expect(await within(region).findByText('Respaldo: cada 30 s')).toBeInTheDocument();
    expect(within(region).queryByText('En tiempo real')).not.toBeInTheDocument();
  });

  it('el orden de la columna lateral es actividad, últimas ventas y resumen', async () => {
    ventaLista({ ...PANEL, surtidores: SURTIDORES });
    montar('/venta');
    await screen.findByRole('region', { name: 'Resumen de caja' });
    const titulos = within(screen.getByRole('complementary', { name: 'Turno' }))
      .getAllByRole('heading', { level: 2 })
      .map((h) => h.textContent);
    expect(titulos).toEqual(['Actividad de la isla', 'Últimas ventas del turno', 'Resumen de caja']);
  });
});
