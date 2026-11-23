import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

// Dinero como número JSON, igual que la API real.
function caja(sobrescribir: Record<string, unknown> = {}) {
  return {
    id: 7,
    estacionId: 1,
    estacionCodigo: 'EST-1',
    operadorNombre: 'Luis Pérez',
    turno: 'Mañana',
    fecha: '2026-11-22',
    abiertoEn: '2026-11-22T11:00:00Z',
    entregadoEn: '2026-11-22T19:00:00Z',
    estado: 'ENTREGADO',
    montoInicial: 100,
    efectivoEsperado: 400,
    efectivoDeclarado: 398,
    observacion: 'Faltó un billete',
    resumen: {
      ventas: 12,
      anuladas: 1,
      total: 500.5,
      porMedioDePago: { EFECTIVO: 300, TARJETA: 200.5 },
      ingresos: 20,
      egresos: 5,
    },
    terminales: [
      { terminalId: 1, codigo: 'T1', nombre: 'Terminal 1', desde: '2026-11-22T11:00:00Z', hasta: '2026-11-22T15:00:00Z' },
      { terminalId: 2, codigo: 'T2', nombre: 'Terminal 2', desde: '2026-11-22T15:00:00Z' },
    ],
    movimientos: [{ id: 1, tipo: 'EGRESO', monto: 5, motivo: 'Compra de bolsas', fechaHora: '2026-11-22T13:00:00Z' }],
    ...sobrescribir,
  };
}

type Estado = { gets: number; cierres: unknown[] };

/** Sesión del rol dado; el detalle y el cierre se responden con lo que pasen las pruebas. */
function preparar(
  rol = 'ADMIN',
  detalle: (cuenta: number) => Response | Promise<Response> = () => HttpResponse.json(caja()),
  cierre: () => Response | Promise<Response> = () => HttpResponse.json(caja({ estado: 'CERRADO', efectivoContado: 396, diferencia: -2 })),
): Estado {
  const estado: Estado = { gets: 0, cierres: [] };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/cajas`, () => HttpResponse.json([])),
    http.get(`${BASE}/api/v1/cajas/7`, () => {
      estado.gets += 1;
      return detalle(estado.gets);
    }),
    http.post(`${BASE}/api/v1/cajas/7/cierre`, async ({ request }) => {
      estado.cierres.push(await request.json());
      return cierre();
    }),
  );
  return estado;
}

const campoEfectivo = () => screen.getByLabelText('Efectivo contado (S/)');

describe('Caja', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('muestra el detalle: estado, importes, medios de pago, terminales y movimientos', async () => {
    preparar();
    montar('/cajas/7');
    expect(await screen.findByRole('heading', { level: 1, name: 'Caja de Luis Pérez' })).toBeInTheDocument();
    expect(screen.getByText('Entregada, por cerrar')).toBeInTheDocument();
    expect(screen.getByText('Faltó un billete')).toBeInTheDocument();
    const medios = screen.getByRole('table', { name: 'Resumen por medio de pago' });
    expect(within(medios).getByText('S/ 300.00')).toBeInTheDocument();
    expect(within(medios).getByText('S/ 200.50')).toBeInTheDocument();
    const terminales = screen.getByRole('table', { name: 'Terminales donde trabajó' });
    expect(within(terminales).getByText('en curso')).toBeInTheDocument();
    expect(within(screen.getByRole('table', { name: 'Movimientos de caja' })).getByText('Compra de bolsas')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Volver a las cajas' })).toHaveAttribute('href', '/cajas');
  });

  it('el DUENO ve el detalle pero no el formulario de cierre', async () => {
    preparar('DUENO');
    montar('/cajas/7');
    await screen.findByRole('heading', { level: 1, name: 'Caja de Luis Pérez' });
    expect(screen.queryByRole('heading', { name: 'Contar y cerrar la caja' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cerrar caja' })).not.toBeInTheDocument();
  });

  it('una caja abierta o ya cerrada no ofrece el cierre ni al ADMIN', async () => {
    preparar('ADMIN', () => HttpResponse.json(caja({ estado: 'CERRADO', efectivoContado: 398, diferencia: 0, cerradoPor: 'ana', cerradoEn: '2026-11-22T20:00:00Z' })));
    montar('/cajas/7');
    expect(await screen.findByText('Cerrada')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cerrar caja' })).not.toBeInTheDocument();
    expect(screen.getByText(/cerrada por ana/)).toBeInTheDocument();
  });

  it.each([
    ['', 'Escribe el efectivo contado con números, por ejemplo 125.50'],
    ['-3', 'Escribe el efectivo contado con números, por ejemplo 125.50'],
    ['1e3', 'Escribe el efectivo contado con números, por ejemplo 125.50'],
    ['12.505', 'Hasta 10 enteros y 2 decimales'],
    ['12345678901', 'Hasta 10 enteros y 2 decimales'],
  ])('efectivo %j -> mensaje claro, foco en el campo y nada se envia', async (escrito, mensaje) => {
    const api = preparar();
    montar('/cajas/7');
    await screen.findByRole('heading', { name: 'Contar y cerrar la caja' });
    const usuario = userEvent.setup();
    if (escrito !== '') await usuario.type(campoEfectivo(), escrito);
    await usuario.click(screen.getByRole('button', { name: 'Cerrar caja' }));
    expect(await screen.findByText(mensaje)).toBeInTheDocument();
    expect(campoEfectivo()).toHaveFocus();
    expect(campoEfectivo()).toHaveAttribute('aria-invalid', 'true');
    expect(api.cierres).toHaveLength(0);
  });

  it('envia el efectivo como TEXTO («12,50» -> "12.50") y la observacion; el ADMIN ve «faltan S/ 2.00»', async () => {
    const api = preparar();
    montar('/cajas/7');
    await screen.findByRole('heading', { name: 'Contar y cerrar la caja' });
    const usuario = userEvent.setup();
    await usuario.type(campoEfectivo(), '125,50');
    await usuario.type(screen.getByLabelText('Observación'), 'Conteo con el operador');
    await usuario.click(screen.getByRole('button', { name: 'Cerrar caja' }));

    expect(await screen.findByText('Caja de Luis Pérez cerrada: faltan S/ 2.00.')).toBeInTheDocument();
    expect(screen.getByText('Caja de Luis Pérez cerrada: faltan S/ 2.00.').closest('[role="status"]')).not.toBeNull();
    expect(api.cierres).toEqual([{ efectivoContado: '125.50', observacion: 'Conteo con el operador' }]);
    expect(typeof (api.cierres[0] as { efectivoContado: unknown }).efectivoContado).toBe('string');
  });

  it('sin observacion no manda el campo y un cierre exacto dice «cuadra exacto»', async () => {
    const api = preparar('ADMIN', undefined, () => HttpResponse.json(caja({ estado: 'CERRADO', diferencia: 0 })));
    montar('/cajas/7');
    await screen.findByRole('heading', { name: 'Contar y cerrar la caja' });
    const usuario = userEvent.setup();
    await usuario.type(campoEfectivo(), '398');
    await usuario.click(screen.getByRole('button', { name: 'Cerrar caja' }));
    expect(await screen.findByText('Caja de Luis Pérez cerrada: cuadra exacto.')).toBeInTheDocument();
    expect(api.cierres).toEqual([{ efectivoContado: '398' }]);
  });

  it('un 422 «La caja no está entregada» se muestra, el detalle se vuelve a pedir y el formulario desaparece', async () => {
    const api = preparar(
      'ADMIN',
      (cuenta) => HttpResponse.json(cuenta === 1 ? caja() : caja({ estado: 'CERRADO', cerradoPor: 'otro', efectivoContado: 398, diferencia: 0 })),
      () => HttpResponse.json({ title: 'Unprocessable', detail: 'La caja no está entregada' }, { status: 422 }),
    );
    montar('/cajas/7');
    await screen.findByRole('heading', { name: 'Contar y cerrar la caja' });
    const usuario = userEvent.setup();
    await usuario.type(campoEfectivo(), '398');
    await usuario.click(screen.getByRole('button', { name: 'Cerrar caja' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('La caja no está entregada');
    await waitFor(() => expect(api.gets).toBeGreaterThanOrEqual(2));
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Cerrar caja' })).not.toBeInTheDocument());
    expect(screen.getByText('Cerrada')).toBeInTheDocument();
  });

  it('una caja inexistente (404) dice «No encontramos esa caja» con enlace a la lista', async () => {
    preparar('ADMIN', () => HttpResponse.json({ title: 'Not Found', detail: 'Caja no encontrada' }, { status: 404 }));
    montar('/cajas/7');
    expect(await screen.findByText('No encontramos esa caja')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Volver a las cajas' })).toHaveAttribute('href', '/cajas');
  });
});
