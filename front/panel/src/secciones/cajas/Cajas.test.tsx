import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, FuenteFalsa, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

// Dinero como número JSON, igual que la API real.
function caja(id: number, sobrescribir: Record<string, unknown> = {}) {
  return {
    id,
    estacionId: 1,
    estacionCodigo: 'EST-1',
    operadorNombre: `Operador ${id}`,
    turno: 'Mañana',
    fecha: '2026-11-22',
    abiertoEn: '2026-11-22T11:00:00Z',
    estado: 'ENTREGADO',
    montoInicial: 100,
    efectivoEsperado: 400,
    efectivoDeclarado: 398,
    efectivoContado: 398,
    diferencia: -2,
    resumen: { ventas: 12, total: 500.5 },
    ...sobrescribir,
  };
}

/** Sesión del rol dado; guarda los parámetros de cada GET a /cajas. */
function preparar(lista: unknown[], rol = 'ADMIN', enVivo = false) {
  const pedidos: URLSearchParams[] = [];
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () =>
      enVivo ? HttpResponse.json({ ticket: 't' }) : new HttpResponse(null, { status: 503 }),
    ),
    http.get(`${BASE}/api/v1/cajas`, ({ request }) => {
      pedidos.push(new URL(request.url).searchParams);
      return HttpResponse.json(lista);
    }),
  );
  return pedidos;
}

const hoyEnLima = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Lima' }).format(new Date());

describe('Cajas', () => {
  beforeEach(() => {
    fingirPantalla(true);
    FuenteFalsa.todas = [];
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('por defecto pide las cajas por cerrar y las muestra con su diferencia en texto', async () => {
    const pedidos = preparar([caja(7, { operadorNombre: 'Luis Pérez' })]);
    montar('/cajas');

    expect(await screen.findByRole('heading', { level: 1, name: 'Turnos y cajas' })).toBeInTheDocument();
    const fila = (await screen.findByRole('rowheader', { name: 'Luis Pérez' })).closest('tr')!;
    expect(pedidos[0]!.get('estado')).toBe('ENTREGADO');
    expect(pedidos[0]!.get('estacionId')).toBe('1');
    expect(pedidos[0]!.get('fecha')).toBeNull();
    expect(within(fila).getByText('Faltan S/ 2.00')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 500.50')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 400.00')).toBeInTheDocument();
    expect(within(fila).getByRole('link', { name: /^Ver/ })).toHaveAttribute('href', '/cajas/7');
    expect(screen.getByRole('link', { name: 'Por cerrar' })).toHaveAttribute('aria-current', 'page');
    // Con una sola estación en la lista no hay columna Estación.
    expect(screen.queryByRole('columnheader', { name: 'Estación' })).not.toBeInTheDocument();
  });

  it('«Cerradas» pone ?estado=CERRADO&fecha=hoy en la URL y vuelve a pedir con esa fecha', async () => {
    const pedidos = preparar([caja(1)]);
    const enrutador = montar('/cajas');
    await screen.findByRole('rowheader', { name: 'Operador 1' });

    await userEvent.setup().click(screen.getByRole('link', { name: 'Cerradas' }));
    await waitFor(() => expect(pedidos.some((p) => p.get('estado') === 'CERRADO')).toBe(true));
    const parametros = new URLSearchParams(enrutador.state.location.search);
    expect(parametros.get('estado')).toBe('CERRADO');
    expect(parametros.get('fecha')).toBe(hoyEnLima());
    expect(pedidos.find((p) => p.get('estado') === 'CERRADO')!.get('fecha')).toBe(hoyEnLima());
    expect(screen.getByRole('link', { name: 'Cerradas' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByLabelText('Fecha')).toHaveValue(hoyEnLima());
  });

  it('en «Cerradas» filtrar por otra fecha la pone en la URL', async () => {
    const pedidos = preparar([]);
    const enrutador = montar('/cajas?estado=CERRADO&fecha=2026-11-20');
    await waitFor(() => expect(pedidos).toHaveLength(1));
    const usuario = userEvent.setup();
    const fecha = screen.getByLabelText('Fecha');
    await usuario.clear(fecha);
    await usuario.type(fecha, '2026-11-18');
    await usuario.click(screen.getByRole('button', { name: 'Filtrar' }));
    await waitFor(() => expect(pedidos.some((p) => p.get('fecha') === '2026-11-18')).toBe(true));
    expect(new URLSearchParams(enrutador.state.location.search).get('fecha')).toBe('2026-11-18');
  });

  it('«Ver» y «Volver a las cajas» conservan la estación, la pestaña y la fecha', async () => {
    preparar([caja(1)]);
    catalogoDeEstaciones([
      { id: 1, nombre: 'Grifo Central' },
      { id: 2, nombre: 'Grifo Norte' },
    ]);
    servidor.use(http.get(`${BASE}/api/v1/cajas/1`, () => HttpResponse.json(caja(1, { estado: 'CERRADO' }))));
    const enrutador = montar('/cajas?estacion=2&estado=CERRADO&fecha=2026-11-20');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('link', { name: 'Ver la caja de Operador 1' }));
    const volver = await screen.findByRole('link', { name: 'Volver a las cajas' });
    expect(enrutador.state.location.pathname).toBe('/cajas/1');
    expect(new URLSearchParams(enrutador.state.location.search).get('estacion')).toBe('2');

    await usuario.click(volver);
    await screen.findByRole('rowheader', { name: 'Operador 1' });
    expect(enrutador.state.location.pathname).toBe('/cajas');
    const parametros = new URLSearchParams(enrutador.state.location.search);
    expect([parametros.get('estacion'), parametros.get('estado'), parametros.get('fecha')]).toEqual(['2', 'CERRADO', '2026-11-20']);
  });

  it('si falla la lista de estaciones avisa en la cabecera con «Reintentar» y no sigue en silencio', async () => {
    preparar([caja(1)]);
    let llamadas = 0;
    servidor.use(
      http.get(`${BASE}/api/v1/estaciones`, () => {
        llamadas += 1;
        return llamadas <= 2
          ? new HttpResponse(null, { status: 500 })
          : HttpResponse.json([
              { id: 1, nombre: 'Grifo Central' },
              { id: 2, nombre: 'Grifo Norte' },
            ]);
      }),
    );
    montar('/cajas');
    const aviso = await screen.findByRole('alert', {}, { timeout: 4000 });
    expect(aviso).toHaveTextContent('No se pudieron cargar las estaciones');
    await userEvent.setup().click(within(aviso).getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByLabelText('Estación')).toBeInTheDocument();
    expect(screen.queryByText('No se pudieron cargar las estaciones', { exact: false })).not.toBeInTheDocument();
  });

  it('una lista vacia dice «No hay cajas por cerrar»', async () => {
    preparar([]);
    montar('/cajas');
    expect(await screen.findByText('No hay cajas por cerrar')).toBeInTheDocument();
  });

  it('diferencia positiva «Sobran» y cero «Cuadra»; sin dato no inventa nada', async () => {
    preparar([
      caja(1, { diferencia: 3.5 }),
      caja(2, { diferencia: 0 }),
      caja(3, { diferencia: undefined, efectivoContado: undefined, estado: 'ABIERTO' }),
    ]);
    montar('/cajas?estado=ABIERTO');
    expect(await screen.findByText('Sobran S/ 3.50')).toBeInTheDocument();
    expect(screen.getByText('Cuadra')).toBeInTheDocument();
    const sinDato = screen.getByRole('rowheader', { name: 'Operador 3' }).closest('tr')!;
    expect(within(sinDato).queryByText(/Cuadra|Sobran|Faltan/)).not.toBeInTheDocument();
  });

  it('con cajas de mas de una estacion aparece la columna Estación', async () => {
    preparar([caja(1), caja(2, { estacionId: 2, estacionCodigo: 'EST-2' })]);
    montar('/cajas');
    expect(await screen.findByRole('columnheader', { name: 'Estación' })).toBeInTheDocument();
    expect(screen.getByText('EST-2')).toBeInTheDocument();
  });

  it('un evento caja vuelve a pedir la lista', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const pedidos = preparar([caja(1)], 'ADMIN', true);
    montar('/cajas');
    await screen.findByRole('rowheader', { name: 'Operador 1' });
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open');
    expect(await screen.findByText('En vivo')).toBeInTheDocument();
    await waitFor(() => expect(pedidos.length).toBeGreaterThanOrEqual(1));
    const antes = pedidos.length;
    // La puesta al día de `open` abrió la ventana de 5 s: se adelanta el reloj para ver el aviso.
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 6000 });
    FuenteFalsa.todas[0]!.emitir('caja');
    await waitFor(() => expect(pedidos.length).toBeGreaterThan(antes));
  });

  it('el menu tiene «Turnos y cajas» en Operación', async () => {
    preparar([]);
    montar('/cajas');
    const grupo = await screen.findByRole('list', { name: 'Operación' });
    expect(within(grupo).getByRole('link', { name: 'Turnos y cajas' })).toHaveAttribute('href', '/cajas');
  });
});
