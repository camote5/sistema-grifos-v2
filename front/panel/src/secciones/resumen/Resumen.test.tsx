import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

// Dinero y volúmenes llegan como números JSON, igual que en la API real (el esquema los tipa `number`).
function estacion(sobrescribir: Record<string, unknown> = {}) {
  return {
    estacionId: 1,
    codigo: 'EST-1',
    nombre: 'Grifo Central',
    bloqueada: false,
    bloqueoMotivo: null,
    hoy: {
      ventas: 42,
      total: 1024.8,
      galones: 210.5,
      porMedioDePago: { EFECTIVO: 800.3, TARJETA: 224.5 },
      ayerMismaHora: 900,
      variacion: 12.5,
      ultimaVenta: '2026-11-22T19:05:00Z',
      volumenes: [
        { unidad: 'GAL', cantidad: 210.5 },
        { unidad: 'M3', cantidad: 35.2 },
      ],
    },
    islas: [{ islaId: 1, codigo: 'I1', nombre: 'Isla 1', activa: true, surtidores: 2, total: 500 }],
    cajasAbiertas: [
      {
        cajaId: 128,
        operador: 'lperez',
        operadorNombre: 'Luis Pérez',
        desde: '2026-11-22T11:00:00Z',
        turno: 'Mañana',
        terminalActual: 'T1',
        ventas: 20,
        total: 500,
        efectivoEsperado: 400,
      },
    ],
    cajasPorCerrar: 0,
    terminales: [{ terminalId: 1, codigo: 'T1', nombre: 'Terminal 1', isla: 'Isla 1', ocupante: 'lperez', ocupanteNombre: 'Luis Pérez' }],
    tanques: [
      { tanqueId: 1, tanque: 'T-01', producto: 'Diésel B5', stockGal: 4785, capacidadGal: 8000, porcentaje: 59.8, nivel: 'NORMAL', unidad: 'GAL' },
      { tanqueId: 2, tanque: 'T-02', producto: 'Gasohol 90', stockGal: 900, capacidadGal: 8000, porcentaje: 11.3, nivel: 'BAJO', unidad: 'GAL' },
    ],
    ultimasVentas: [
      {
        ventaId: 100,
        fechaHora: '2026-11-22T19:05:00Z',
        isla: 'Isla 1',
        operador: 'Luis Pérez',
        productos: 'Diésel B5',
        galones: 5,
        unidad: 'GAL',
        total: 82.5,
        medioPago: 'EFECTIVO',
        comprobante: 'B001-123',
        estadoComprobante: 'ACEPTADO',
        estado: 'EMITIDA',
      },
    ],
    comprobantes: { enCola: 0, rechazadosHoy: 0, colaDesde: null },
    alertas: ['Gasohol 90 (T-02) al 11.3 %: nivel bajo'],
    actualizadoEn: '2026-11-22T19:06:00Z',
    ...sobrescribir,
  };
}

// jsdom no trae EventSource: un doble que deja emitir eventos desde la prueba.
class FuenteFalsa {
  static todas: FuenteFalsa[] = [];
  oyentes = new Map<string, Array<() => void>>();
  constructor(public url: string) {
    FuenteFalsa.todas.push(this);
  }
  addEventListener(nombre: string, fn: () => void) {
    this.oyentes.set(nombre, [...(this.oyentes.get(nombre) ?? []), fn]);
  }
  close() {}
  emitir(nombre: string) {
    this.oyentes.get(nombre)?.forEach((fn) => fn());
  }
}

const DOS_ESTACIONES = [
  { id: 1, nombre: 'Grifo Central' },
  { id: 2, nombre: 'Grifo Norte' },
];

function sesionActiva(estaciones: () => Response | Promise<Response>, ticketCaido = true, catalogo = [DOS_ESTACIONES[0]!]) {
  catalogoDeEstaciones(catalogo);
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () =>
      ticketCaido ? new HttpResponse(null, { status: 503 }) : HttpResponse.json({ ticket: 't' }),
    ),
    http.get(`${BASE}/api/v1/monitoreo/estaciones`, estaciones),
  );
}

describe('Resumen', () => {
  beforeEach(() => {
    fingirPantalla(true);
    FuenteFalsa.todas = [];
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  // Reloj falso solo en lo que usa la ventana y el reintento; avanza también solo para no frenar a msw ni al DOM.
  const relojFalso = () => vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'], shouldAdvanceTime: true });

  it('muestra indicadores, tanques con nivel en texto, medios de pago, cajas y la tabla de ultimas ventas', async () => {
    sesionActiva(() => HttpResponse.json([estacion()]));
    montar('/');

    expect(await screen.findByRole('heading', { level: 1, name: 'Resumen' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { level: 2, name: 'Grifo Central' })).toBeInTheDocument();

    const indicadores = screen.getByRole('region', { name: 'Indicadores de hoy' });
    expect(within(indicadores).getByText('S/ 1,024.80')).toBeInTheDocument();
    expect(within(indicadores).getByText('42')).toBeInTheDocument();
    expect(within(indicadores).getByText('Ticket promedio S/ 24.40')).toBeInTheDocument();
    expect(within(indicadores).getByText('210.500 gal')).toBeInTheDocument();
    expect(within(indicadores).getByText('y 35.20 m³ de GNV')).toBeInTheDocument();
    expect(within(indicadores).getByText(/\+12\.5 % frente a ayer a esta hora/)).toBeInTheDocument();
    expect(within(indicadores).getByText('Gasohol 90 (T-02) al 11.3 %: nivel bajo')).toBeInTheDocument();
    // Cada alerta es un enlace a la pantalla donde se atiende.
    expect(within(indicadores).getByRole('link', { name: 'Gasohol 90 (T-02) al 11.3 %: nivel bajo' })).toHaveAttribute('href', '/tanques');

    const tanques = screen.getByRole('region', { name: 'Niveles de combustible' });
    const normal = within(tanques).getByRole('listitem', { name: /T-01/ });
    expect(within(normal).getByText('T-01 · Diésel B5')).toBeInTheDocument();
    expect(within(normal).getByText('4,785.000 gal de 8,000.000 gal · 59.8 %')).toBeInTheDocument();
    expect(within(normal).getByText('Normal')).toBeInTheDocument();
    expect(within(normal).getByRole('img', { name: 'Diésel B5: 59.8 %, nivel normal' })).toBeInTheDocument();
    const bajo = within(tanques).getByRole('listitem', { name: /T-02/ });
    expect(within(bajo).getByText('Bajo')).toBeInTheDocument();

    const medios = screen.getByRole('region', { name: 'Ventas por medio de pago' });
    expect(within(medios).getByText('S/ 800.30')).toBeInTheDocument();
    expect(within(medios).getByText('78 %')).toBeInTheDocument();
    expect(within(medios).getByText('Tarjeta')).toBeInTheDocument();
    expect(within(medios).getByRole('img', { name: 'Efectivo 78 %, tarjeta 22 %' })).toBeInTheDocument();
    expect(within(medios).getByText('S/ 224.50')).toBeInTheDocument();

    const cajas = screen.getByRole('region', { name: 'Islas y cajas' });
    expect(within(cajas).getByRole('heading', { name: 'Isla 1' })).toBeInTheDocument();
    expect(within(cajas).getByText('Atendiendo')).toBeInTheDocument();
    expect(within(cajas).getByText('Luis Pérez · Terminal T1')).toBeInTheDocument();
    expect(within(cajas).getByText('Caja #128 abierta desde las 06:00 · 20 ventas')).toBeInTheDocument();
    expect(within(cajas).getByText(/Mañana/)).toBeInTheDocument();
    expect(within(cajas).getByText('S/ 500.00')).toBeInTheDocument();

    const tabla = screen.getByRole('table', { name: 'Últimas transacciones' });
    expect(within(tabla).getByRole('rowheader', { name: '14:05' })).toBeInTheDocument();
    expect(within(tabla).getByText('Diésel B5')).toBeInTheDocument();
    expect(within(tabla).getByText('5.000 gal')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Ver todas en Comprobantes' })).toHaveAttribute('href', '/comprobantes');
    expect(within(tabla).getByText('S/ 82.50')).toBeInTheDocument();
    expect(within(tabla).getByText('B001-123')).toBeInTheDocument();
    expect(within(tabla).getByText('Aceptado')).toBeInTheDocument();

    expect(screen.queryByText('Estación bloqueada')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Estación')).not.toBeInTheDocument();
  });

  it('variacion nula dice que no hay datos de ayer; negativa lleva flecha y signo', async () => {
    sesionActiva(() => HttpResponse.json([estacion({ hoy: { ...estacion().hoy, variacion: null } })]));
    montar('/');
    expect(await screen.findByText('Sin datos de ayer')).toBeInTheDocument();
  });

  it('variacion negativa se muestra con texto y flecha', async () => {
    sesionActiva(() => HttpResponse.json([estacion({ hoy: { ...estacion().hoy, variacion: -3.4 } })]));
    montar('/');
    expect(await screen.findByText(/-3\.4 % frente a ayer a esta hora/)).toBeInTheDocument();
  });

  it('una estacion bloqueada lo dice con pastilla y motivo', async () => {
    sesionActiva(() => HttpResponse.json([estacion({ bloqueada: true, bloqueoMotivo: 'Línea de crédito suspendida' })]));
    montar('/');
    expect(await screen.findByText('Estación bloqueada')).toBeInTheDocument();
    expect(screen.getByText('Línea de crédito suspendida')).toBeInTheDocument();
  });

  it('con dos estaciones hay selector, por defecto la primera, y al elegir otra la URL lleva ?estacion=', async () => {
    sesionActiva(() =>
      HttpResponse.json([estacion(), estacion({ estacionId: 2, nombre: 'Grifo Norte', hoy: { ...estacion().hoy, total: 99 } })]),
      true,
      DOS_ESTACIONES,
    );
    const enrutador = montar('/');
    const selector = await screen.findByLabelText('Estación');
    expect(await screen.findByRole('heading', { level: 2, name: 'Grifo Central' })).toBeInTheDocument();

    await userEvent.setup().selectOptions(selector, 'Grifo Norte');
    expect(await screen.findByRole('heading', { level: 2, name: 'Grifo Norte' })).toBeInTheDocument();
    expect(screen.getAllByText('S/ 99.00').length).toBeGreaterThan(0);
    expect(enrutador.state.location.search).toBe('?estacion=2');
  });

  it('?estacion= en la URL elige la estacion al abrir', async () => {
    sesionActiva(() => HttpResponse.json([estacion(), estacion({ estacionId: 2, nombre: 'Grifo Norte' })]), true, DOS_ESTACIONES);
    montar('/?estacion=2');
    expect(await screen.findByRole('heading', { level: 2, name: 'Grifo Norte' })).toBeInTheDocument();
    expect(screen.getByLabelText('Estación')).toHaveValue('2');
  });

  it('«Ver tanques» lleva a la lista de tanques y conserva la estacion elegida', async () => {
    sesionActiva(() => HttpResponse.json([estacion(), estacion({ estacionId: 2, nombre: 'Grifo Norte' })]), true, DOS_ESTACIONES);
    montar('/?estacion=2');
    await screen.findByRole('heading', { level: 2, name: 'Grifo Norte' });
    expect(screen.getByRole('link', { name: 'Ver tanques' })).toHaveAttribute('href', '/tanques?estacion=2');
  });

  it('el Resumen no ofrece «Cambiar precio»: los precios los publica ms-precios y el dueño', async () => {
    sesionActiva(() => HttpResponse.json([estacion()]));
    montar('/');
    await screen.findByRole('heading', { level: 2, name: 'Grifo Central' });
    expect(screen.queryByRole('link', { name: 'Cambiar precio' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cambiar precio' })).not.toBeInTheDocument();
  });

  it('un evento venta vuelve a pedir el monitoreo, pero no antes de que cierre la ventana de 5 s', async () => {
    relojFalso();
    vi.stubGlobal('EventSource', FuenteFalsa);
    let pedidos = 0;
    sesionActiva(() => {
      pedidos += 1;
      return HttpResponse.json([estacion()]);
    }, false);
    montar('/');
    await screen.findByRole('heading', { level: 2, name: 'Grifo Central' });
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open');
    expect(await screen.findByText('En vivo')).toBeInTheDocument();
    // Al conectar se pone al día una vez y eso abre la ventana de 5 s.
    await waitFor(() => expect(pedidos).toBe(2));

    FuenteFalsa.todas[0]!.emitir('venta');
    await vi.advanceTimersByTimeAsync(400);
    expect(pedidos).toBe(2); // sin consulta inmediata extra
    await vi.advanceTimersByTimeAsync(4_700); // cierra la ventana de 5 s
    await waitFor(() => expect(pedidos).toBe(3)); // una al cerrar la ventana
  });

  it('con la API caida muestra el error en un alert y Reintentar vuelve a pedir', async () => {
    relojFalso();
    let caida = true;
    sesionActiva(() =>
      caida
        ? HttpResponse.json({ title: 'Error', detail: 'Servicio no disponible', status: 503 }, { status: 503 })
        : HttpResponse.json([estacion()]),
    );
    montar('/');
    // vi.waitFor adelanta el reloj falso en cada intento: el reintento de la consulta (1 s) no cuesta tiempo real.
    const alerta = await vi.waitFor(() => screen.getByRole('alert'), { timeout: 5_000 });
    expect(alerta).toHaveTextContent('Servicio no disponible');
    caida = false;
    await userEvent.setup().click(within(alerta).getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByRole('heading', { level: 2, name: 'Grifo Central' })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('un refetch fallido deja los datos a la vista y pone el error con Reintentar encima', async () => {
    relojFalso();
    vi.stubGlobal('EventSource', FuenteFalsa);
    let pedidos = 0;
    sesionActiva(() => {
      pedidos += 1;
      return pedidos === 1
        ? HttpResponse.json([estacion()])
        : pedidos === 2 || pedidos === 3
          ? HttpResponse.json({ title: 'Error', detail: 'Servicio no disponible', status: 503 }, { status: 503 })
          : HttpResponse.json([estacion()]);
    }, false);
    montar('/');
    await screen.findByRole('heading', { level: 2, name: 'Grifo Central' });
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open'); // la puesta al día vuelve a pedir y falla (con un reintento)

    // vi.waitFor adelanta el reloj falso en cada intento: el reintento de la consulta (1 s) no cuesta tiempo real.
    const alerta = await vi.waitFor(() => screen.getByRole('alert'), { timeout: 5_000 });
    expect(alerta).toHaveTextContent('Servicio no disponible');
    expect(screen.getByRole('heading', { level: 2, name: 'Grifo Central' })).toBeInTheDocument();
    expect(screen.getByText('S/ 1,024.80')).toBeInTheDocument();
    await userEvent.setup().click(within(alerta).getByRole('button', { name: 'Reintentar' }));
    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument());
    expect(screen.getByText('S/ 1,024.80')).toBeInTheDocument();
  });

  it('montos en cero o diminutos se muestran como soles; los ausentes dicen Sin dato y no inventan 0', async () => {
    const hoy = { ...estacion().hoy, total: 0, porMedioDePago: { EFECTIVO: 1e-7 } };
    const { porcentaje: _omitido, ...sinPorcentaje } = estacion().tanques[0]!;
    sesionActiva(() => HttpResponse.json([estacion({ hoy, tanques: [sinPorcentaje] })]));
    montar('/');
    const indicadores = await screen.findByRole('region', { name: 'Indicadores de hoy' });
    expect(within(indicadores).getByText('S/ 0.00')).toBeInTheDocument();
    expect(within(screen.getByRole('region', { name: 'Ventas por medio de pago' })).getByText('S/ 0.00')).toBeInTheDocument();
    // Tanque sin porcentaje: texto y sin barra.
    const tanque = within(screen.getByRole('region', { name: 'Niveles de combustible' })).getByRole('listitem', { name: /T-01/ });
    expect(within(tanque).getByText('4,785.000 gal de 8,000.000 gal · Sin dato')).toBeInTheDocument();
    expect(within(tanque).getByRole('img', { name: 'Diésel B5: Sin dato' })).toBeInTheDocument();
    expect(document.body).not.toHaveTextContent('NaN');
  });

  it('un tanque sin capacidad dice Sin dato y su barra queda en 0 %', async () => {
    const { capacidadGal: _c, porcentaje: _p, ...sinCapacidad } = estacion().tanques[0]!;
    sesionActiva(() => HttpResponse.json([estacion({ tanques: [sinCapacidad] })]));
    montar('/');
    const tanque = within(await screen.findByRole('region', { name: 'Niveles de combustible' })).getByRole('listitem', { name: /T-01/ });
    expect(within(tanque).getByText('Sin dato')).toBeInTheDocument();
    expect(tanque.querySelector('.resumen-barra__relleno--normal')).toHaveAttribute('width', '0%');
  });

  it('con total 0 los porcentajes por medio de pago son 0 y no hay NaN', async () => {
    const hoy = { ...estacion().hoy, ventas: 0, total: 0, porMedioDePago: { EFECTIVO: 0, TARJETA: 0 } };
    sesionActiva(() => HttpResponse.json([estacion({ hoy })]));
    montar('/');
    const medios = await screen.findByRole('region', { name: 'Ventas por medio de pago' });
    expect(within(medios).getAllByText('0 %')).toHaveLength(2);
    expect(document.body).not.toHaveTextContent('NaN');
  });

  it('la cabecera trae la fecha de hoy en Lima y avisa cuando los datos no llegan en vivo', async () => {
    sesionActiva(() => HttpResponse.json([estacion()]));
    montar('/');
    const titulo = await screen.findByRole('heading', { level: 1, name: 'Resumen' });
    const cabecera = titulo.closest('header')!;
    expect(cabecera).toHaveTextContent(/[A-ZÁÉÍÓÚ][a-záéíóú]+ \d{1,2} de [a-záéíóú]+/);
    expect(cabecera).not.toHaveTextContent('se actualiza con cada venta');
    await waitFor(() => expect(within(cabecera).getByRole('status')).toHaveTextContent('Respaldo: cada 30 s'));
  });

  it('una caja sin terminal conocida en ninguna isla igual se muestra, y una isla sin caja dice Sin operador', async () => {
    sesionActiva(() =>
      HttpResponse.json([
        estacion({
          terminales: [],
          islas: [
            { islaId: 1, codigo: 'I1', nombre: 'Isla 1', activa: true, surtidores: 2 },
            { islaId: 2, codigo: 'I2', nombre: 'Isla 2', activa: true, surtidores: 2, total: 0 },
          ],
        }),
      ]),
    );
    montar('/');
    const cajas = await screen.findByRole('region', { name: 'Islas y cajas' });
    expect(within(cajas).getAllByText('Sin operador')).toHaveLength(2);
    expect(within(cajas).getByText('Luis Pérez · Terminal T1')).toBeInTheDocument();
    expect(within(cajas).getByText('Caja #128 abierta desde las 06:00 · 20 ventas')).toBeInTheDocument();
  });

  it('una isla cuya terminal espera aprobar el ingreso dice Por aprobar, con el nombre del operador', async () => {
    sesionActiva(() =>
      HttpResponse.json([
        estacion({
          cajasAbiertas: [],
          terminales: [{ terminalId: 1, codigo: 'T1', nombre: 'Terminal 1', isla: 'Isla 1', ocupante: 'mrios', ocupanteNombre: 'Marta Ríos', ocupantePendiente: true }],
        }),
      ]),
    );
    montar('/');
    const cajas = await screen.findByRole('region', { name: 'Islas y cajas' });
    const isla = within(cajas).getByRole('heading', { name: 'Isla 1' }).closest('article')!;
    expect(within(isla).getByText('Por aprobar')).toHaveClass('g-pastilla--ambar');
    expect(within(isla).getByText('Ingreso de Marta Ríos por aprobar')).toBeInTheDocument();
    expect(within(isla).getByText('Sin operador · Terminal T1')).toBeInTheDocument();
    expect(within(isla).queryByText('Sin operador')).not.toBeInTheDocument();
    expect(within(isla).queryByText('Atendiendo')).not.toBeInTheDocument();
  });

  it('una venta de GNV se rotula en m³ y una que mezcla unidades dice Sin dato', async () => {
    const base = estacion().ultimasVentas[0]!;
    sesionActiva(() =>
      HttpResponse.json([
        estacion({
          ultimasVentas: [
            { ...base, ventaId: 101, productos: 'GNV', galones: 12, unidad: 'M3', comprobante: 'B001-124' },
            { ...base, ventaId: 102, productos: 'GNV, Agua', galones: 13, unidad: null, comprobante: 'B001-125' },
          ],
        }),
      ]),
    );
    montar('/');
    const tabla = await screen.findByRole('table', { name: 'Últimas transacciones' });
    expect(within(tabla).getByText('12.00 m³')).toBeInTheDocument();
    expect(within(tabla).queryByText(/gal$/)).not.toBeInTheDocument();
    const mixta = within(tabla).getByText('B001-125').closest('tr')!;
    expect(within(mixta).getByText('Sin dato')).toBeInTheDocument();
    expect(within(mixta).queryByText('13.000 gal')).not.toBeInTheDocument();
  });

  it('un día solo de GNV muestra 0 gal y el GNV aparte, sin caer a hoy.galones', async () => {
    const hoy = { ...estacion().hoy, galones: 35.2, volumenes: [{ unidad: 'M3', cantidad: 35.2 }] };
    sesionActiva(() => HttpResponse.json([estacion({ hoy })]));
    montar('/');
    const indicadores = await screen.findByRole('region', { name: 'Indicadores de hoy' });
    expect(within(indicadores).getByText('0.000 gal')).toBeInTheDocument();
    expect(within(indicadores).getByText('y 35.20 m³ de GNV')).toBeInTheDocument();
  });

  it('el total de una isla es el de la API, no la suma de sus cajas', async () => {
    const caja = estacion().cajasAbiertas[0]!;
    sesionActiva(() =>
      HttpResponse.json([
        estacion({
          cajasAbiertas: [caja, { ...caja, cajaId: 129, operador: 'mrios', operadorNombre: 'Marta Ríos', total: 300 }],
          islas: [{ islaId: 1, codigo: 'I1', nombre: 'Isla 1', activa: true, surtidores: 2, total: 812.4 }],
          terminales: [
            { terminalId: 1, codigo: 'T1', nombre: 'Terminal 1', isla: 'Isla 1', ocupante: 'lperez', ocupanteNombre: 'Luis Pérez' },
            { terminalId: 2, codigo: 'T2', nombre: 'Terminal 2', isla: 'Isla 1', ocupante: 'mrios', ocupanteNombre: 'Marta Ríos' },
          ],
        }),
      ]),
    );
    montar('/');
    const cajas = await screen.findByRole('region', { name: 'Islas y cajas' });
    expect(within(cajas).getByText('S/ 812.40')).toBeInTheDocument();
    expect(within(cajas).queryByText('S/ 800.00')).not.toBeInTheDocument();
  });

  it('con una caja abierta la isla sigue en Atendiendo aunque otro ingreso espere aprobar', async () => {
    sesionActiva(() =>
      HttpResponse.json([
        estacion({
          terminales: [{ terminalId: 1, codigo: 'T1', nombre: 'Terminal 1', isla: 'Isla 1', ocupante: 'mrios', ocupanteNombre: 'Marta Ríos', ocupantePendiente: true }],
        }),
      ]),
    );
    montar('/');
    const cajas = await screen.findByRole('region', { name: 'Islas y cajas' });
    expect(within(cajas).getByText('Atendiendo')).toBeInTheDocument();
    expect(within(cajas).queryByText('Por aprobar')).not.toBeInTheDocument();
  });

  it('un total ausente dice Sin dato, no S/ 0.00', async () => {
    const { total: _total, ...hoy } = estacion().hoy;
    sesionActiva(() => HttpResponse.json([estacion({ hoy })]));
    montar('/');
    const indicadores = await screen.findByRole('region', { name: 'Indicadores de hoy' });
    expect(within(indicadores).getByText('Sin dato')).toBeInTheDocument();
    expect(within(indicadores).queryByText('S/ 0.00')).not.toBeInTheDocument();
  });

  it('una fecha inválida de la API no rompe el Resumen: la hora queda vacía', async () => {
    const venta = { ...estacion().ultimasVentas[0]!, fechaHora: 'no-es-fecha' };
    const caja = { ...estacion().cajasAbiertas[0]!, desde: 'tampoco' };
    sesionActiva(() => HttpResponse.json([estacion({ ultimasVentas: [venta], cajasAbiertas: [caja] })]));
    montar('/');
    expect(await screen.findByRole('heading', { level: 2, name: 'Grifo Central' })).toBeInTheDocument();
    expect(screen.getByText('Caja #128 abierta · 20 ventas')).toBeInTheDocument();
    expect(screen.getByRole('table', { name: 'Últimas transacciones' })).toBeInTheDocument();
  });

  it('una caja sin cantidad de ventas no inventa un 0', async () => {
    const { ventas: _v, ...caja } = estacion().cajasAbiertas[0]!;
    sesionActiva(() => HttpResponse.json([estacion({ cajasAbiertas: [caja] })]));
    montar('/');
    expect(await screen.findByText('Caja #128 abierta desde las 06:00')).toBeInTheDocument();
    expect(screen.queryByText(/0 ventas/)).not.toBeInTheDocument();
  });

  it('un nivel desconocido o ausente pinta la barra en gris neutro, no en verde', async () => {
    const { nivel: _n, ...sinNivel } = estacion().tanques[0]!;
    sesionActiva(() => HttpResponse.json([estacion({ tanques: [sinNivel] })]));
    montar('/');
    const tanque = within(await screen.findByRole('region', { name: 'Niveles de combustible' })).getByRole('listitem', { name: /T-01/ });
    expect(tanque.querySelector('.resumen-barra__relleno--neutro')).toHaveAttribute('width', '59.8%');
    expect(tanque.querySelector('.resumen-barra__relleno--normal')).toBeNull();
  });

  it('sin estaciones lo dice', async () => {
    sesionActiva(() => HttpResponse.json([]));
    montar('/');
    expect(await screen.findByText('No hay estaciones para mostrar')).toBeInTheDocument();
  });
});
