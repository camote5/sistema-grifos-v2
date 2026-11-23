import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const CLIENTE = {
  id: 1,
  ruc: '20100000001',
  razonSocial: 'Transportes 1 SAC',
  direccion: 'Av. Lima 1',
  limiteCredito: 5000,
  saldoPendiente: 1250.5,
  disponible: 3749.5,
  activo: true,
  estadoLinea: 'ACTIVA',
};

function linea(sobrescribir: Record<string, unknown> = {}) {
  return {
    limite: 5000,
    deuda: 1250.5,
    disponible: 3749.5,
    estado: 'ACTIVA',
    porSistema: false,
    desde: '2026-10-01T10:00:00-05:00',
    historial: [
      {
        estadoAnterior: 'ACTIVA',
        estadoNuevo: 'SUSPENDIDA',
        motivo: 'Vencida la cuota de octubre',
        porSistema: true,
        usuarioId: null,
        en: '2026-11-02T08:30:00-05:00',
      },
      { limiteAnterior: 3000, limiteNuevo: 5000, motivo: 'Ampliación pedida por la empresa', porSistema: false, usuarioId: 1, en: '2026-10-05T09:00:00-05:00' },
    ],
    ...sobrescribir,
  };
}

const PERIODOS = [
  { mes: '2026-11-01', cargado: 2000, pagado: 749.5, pendiente: 1250.5, estado: 'PARCIAL' },
  { mes: '2026-10-01', cargado: 900, pagado: 900, pendiente: 0, estado: 'PAGADO' },
];

function cuenta(mes: string, sobrescribir: Record<string, unknown> = {}) {
  return {
    mes: `${mes}-01`,
    estado: mes === '2026-10' ? 'PAGADO' : 'PARCIAL',
    cargado: mes === '2026-10' ? 900 : 2000,
    pagado: mes === '2026-10' ? 900 : 749.5,
    pendiente: mes === '2026-10' ? 0 : 1250.5,
    deudaTotal: 1250.5,
    disponible: 3749.5,
    cargos: [
      {
        ventaId: 11,
        fechaHora: '2026-11-10T15:05:00-05:00',
        comprobante: 'F001-123',
        estadoSunat: 'ACEPTADO',
        placa: 'ABC-123',
        kilometraje: 45200,
        combustibles: 'Gasohol 90',
        monto: 150,
        anulada: false,
      },
      { ventaId: 12, fechaHora: '2026-11-11T09:00:00-05:00', comprobante: 'F001-124', estadoSunat: 'PENDIENTE', monto: 80.25, anulada: true },
    ],
    pagos: [],
    devoluciones: [],
    ...sobrescribir,
  };
}

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN', opciones: { linea?: ReturnType<typeof linea> } = {}) {
  const envios: Envio[] = [];
  const pedidos = { cuentas: [] as Array<string | null>, lineas: 0 };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/clientes/1`, () => HttpResponse.json(CLIENTE)),
    http.get(`${BASE}/api/v1/clientes/1/linea`, () => {
      pedidos.lineas += 1;
      return HttpResponse.json(opciones.linea ?? linea());
    }),
    http.get(`${BASE}/api/v1/clientes/1/periodos`, () => HttpResponse.json(PERIODOS)),
    http.get(`${BASE}/api/v1/clientes/1/cuenta`, ({ request }) => {
      const mes = new URL(request.url).searchParams.get('mes');
      pedidos.cuentas.push(mes);
      return HttpResponse.json(cuenta(mes ?? '2026-11'));
    }),
    http.get(`${BASE}/api/v1/clientes/1/unidades`, () => HttpResponse.json([])),
    http.get(`${BASE}/api/v1/productos`, () => HttpResponse.json([])),
  );
  return { envios, pedidos };
}

function aceptarCambio(envios: Envio[], respuesta: () => Response) {
  servidor.use(
    http.post(`${BASE}/api/v1/clientes/1/linea`, async ({ request }) => {
      envios.push({ metodo: 'POST', ruta: '/clientes/1/linea', cuerpo: await request.json().catch(() => null) });
      return respuesta();
    }),
  );
}

describe('Línea de crédito', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('muestra el estado, el limite, la deuda y el disponible que manda la API (nada se calcula en el front)', async () => {
    preparar();
    montar('/clientes/1/credito');
    expect(await screen.findByRole('heading', { name: 'Transportes 1 SAC' })).toBeInTheDocument();
    expect(screen.getByText(/RUC 20100000001/)).toBeInTheDocument();
    const tarjeta = screen.getByRole('region', { name: 'Estado de la línea' });
    expect(within(tarjeta).getByText('Activa')).toBeInTheDocument();
    expect(within(tarjeta).getByText('S/ 5,000.00')).toBeInTheDocument();
    expect(within(tarjeta).getByText('S/ 1,250.50')).toBeInTheDocument();
    expect(within(tarjeta).getByText('S/ 3,749.50')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Volver a clientes' })).toHaveAttribute('href', '/clientes');
  });

  it('el estado de cuenta del mes: cargos con comprobante, placa, km, combustible, monto y SUNAT', async () => {
    preparar();
    montar('/clientes/1/credito');
    const tabla = await screen.findByRole('table', { name: 'Cargos a crédito del mes' });
    for (const columna of ['Fecha', 'Comprobante', 'Placa', 'Km', 'Combustible', 'A crédito', 'SUNAT']) {
      expect(within(tabla).getByRole('columnheader', { name: columna })).toBeInTheDocument();
    }
    const fila = within(tabla).getByText('F001-123').closest('tr')!;
    expect(within(fila).getByText('10/11/2026 15:05')).toBeInTheDocument();
    expect(within(fila).getByText('ABC-123')).toBeInTheDocument();
    expect(within(fila).getByText('45200')).toBeInTheDocument();
    expect(within(fila).getByText('Gasohol 90')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 150.00')).toBeInTheDocument();
    expect(within(fila).getByText('Aceptado')).toBeInTheDocument();
    // Una venta anulada se marca con texto y sin placa ni km se ve el guion.
    const anulada = within(tabla).getByText('F001-124').closest('tr')!;
    expect(within(anulada).getByText('Anulada')).toBeInTheDocument();
    expect(within(anulada).getAllByText('—').length).toBeGreaterThanOrEqual(2);
    const resumen = screen.getByRole('status', { name: 'Resumen del mes' });
    expect(within(resumen).getByText('S/ 2,000.00')).toBeInTheDocument();
    expect(within(resumen).getByText('S/ 749.50')).toBeInTheDocument();
    expect(within(resumen).getByText('Parcialmente pagado')).toBeInTheDocument();
  });

  it('el historial de la linea: cambio de estado y de limite, motivo y quien lo hizo', async () => {
    preparar();
    montar('/clientes/1/credito');
    const tabla = await screen.findByRole('table', { name: 'Historial de la línea' });
    const estado = within(tabla).getByText('Vencida la cuota de octubre').closest('tr')!;
    expect(within(estado).getByText('Activa → Suspendida')).toBeInTheDocument();
    expect(within(estado).getByText('Sistema')).toBeInTheDocument();
    expect(within(estado).getByText('02/11/2026 08:30')).toBeInTheDocument();
    const limite = within(tabla).getByText('Ampliación pedida por la empresa').closest('tr')!;
    expect(within(limite).getByText(/Límite S\/ 3,000\.00 → S\/ 5,000\.00/)).toBeInTheDocument();
    expect(within(limite).getByText('Administrador')).toBeInTheDocument();
  });

  it('cambiar el limite sin motivo avisa «Indica el motivo» y no envia nada', async () => {
    const api = preparar();
    aceptarCambio(api.envios, () => HttpResponse.json(linea()));
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'Nuevo límite (S/)' }), '6000');
    await usuario.click(screen.getByRole('button', { name: 'Guardar cambio' }));
    expect(await screen.findByText('Indica el motivo.')).toBeInTheDocument();
    expect(api.envios).toEqual([]);
  });

  it('sin estado ni limite pide uno de los dos; un limite mal escrito no se envia', async () => {
    const api = preparar();
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'Motivo (obligatorio)' }), 'Revisión');
    await usuario.click(screen.getByRole('button', { name: 'Guardar cambio' }));
    expect(await screen.findByText('Elige un estado o escribe un nuevo límite.')).toBeInTheDocument();
    await usuario.type(screen.getByRole('textbox', { name: 'Nuevo límite (S/)' }), '12.505');
    await usuario.click(screen.getByRole('button', { name: 'Guardar cambio' }));
    expect(await screen.findByText('El límite admite hasta 10 enteros y 2 decimales')).toBeInTheDocument();
    expect(api.envios).toEqual([]);
  });

  it('el limite viaja como TEXTO con punto, el motivo va recortado y la linea se vuelve a pedir', async () => {
    const api = preparar();
    aceptarCambio(api.envios, () => HttpResponse.json(linea({ limite: 2500.5 })));
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'Nuevo límite (S/)' }), '2500,50');
    await usuario.type(screen.getByRole('textbox', { name: 'Motivo (obligatorio)' }), '  Reducción por mora  ');
    const lineasAntes = api.pedidos.lineas;
    const cuentasAntes = api.pedidos.cuentas.length;
    await usuario.click(screen.getByRole('button', { name: 'Guardar cambio' }));
    expect(await screen.findByText('Línea de crédito actualizada.')).toBeInTheDocument();
    expect(api.envios).toEqual([{ metodo: 'POST', ruta: '/clientes/1/linea', cuerpo: { limite: '2500.50', motivo: 'Reducción por mora' } }]);
    // El cambio mueve el disponible y el estado de cuenta: se piden de nuevo.
    await waitFor(() => expect(api.pedidos.lineas).toBeGreaterThan(lineasAntes));
    await waitFor(() => expect(api.pedidos.cuentas.length).toBeGreaterThan(cuentasAntes));
    // El formulario queda limpio.
    expect(screen.getByRole('textbox', { name: 'Motivo (obligatorio)' })).toHaveValue('');
  });

  it('cambiar solo el estado envia el estado y no el limite; un rechazo de la API se muestra', async () => {
    const api = preparar();
    servidor.use(
      http.post(`${BASE}/api/v1/clientes/1/linea`, async ({ request }) => {
        api.envios.push({ metodo: 'POST', ruta: '/clientes/1/linea', cuerpo: await request.json() });
        return HttpResponse.json({ title: 'Unprocessable', detail: 'La línea ya está suspendida' }, { status: 422 });
      }),
    );
    montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await screen.findByRole('combobox', { name: 'Estado' }), 'SUSPENDIDA');
    await usuario.type(screen.getByRole('textbox', { name: 'Motivo (obligatorio)' }), 'Mora');
    await usuario.click(screen.getByRole('button', { name: 'Guardar cambio' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('La línea ya está suspendida');
    expect(api.envios).toEqual([{ metodo: 'POST', ruta: '/clientes/1/linea', cuerpo: { estado: 'SUSPENDIDA', motivo: 'Mora' } }]);
  });

  it('cambiar de mes pone ?mes= y vuelve a pedir el estado de cuenta de ese mes', async () => {
    const api = preparar();
    const enrutador = montar('/clientes/1/credito');
    const selector = await screen.findByRole('combobox', { name: 'Mes' });
    expect(selector).toHaveValue('2026-11');
    expect(api.pedidos.cuentas[0]).toBeNull();
    expect(within(selector).getByRole('option', { name: '2026-10 · Pagado' })).toBeInTheDocument();

    await userEvent.setup().selectOptions(selector, '2026-10');
    await waitFor(() => expect(new URLSearchParams(enrutador.state.location.search).get('mes')).toBe('2026-10'));
    await waitFor(() => expect(api.pedidos.cuentas.at(-1)).toBe('2026-10'));
    expect(await screen.findByText('Pagado')).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Mes' })).toHaveValue('2026-10');
  });

  it('un ?mes= que no es AAAA-MM se avisa y se muestra el mes actual', async () => {
    const api = preparar();
    montar('/clientes/1/credito?mes=octubre');
    expect(await screen.findByText('El mes debe tener la forma AAAA-MM: se muestra el mes actual.')).toBeInTheDocument();
    await screen.findByRole('table', { name: 'Cargos a crédito del mes' });
    expect(api.pedidos.cuentas).toEqual([null]);
  });

  it('el dueño ve todo (línea, estado de cuenta e historial) sin el formulario de cambio', async () => {
    preparar('DUENO');
    montar('/clientes/1/credito');
    expect(await screen.findByRole('table', { name: 'Cargos a crédito del mes' })).toBeInTheDocument();
    expect(screen.getByRole('table', { name: 'Historial de la línea' })).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Estado de la línea' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Guardar cambio' })).not.toBeInTheDocument();
    expect(screen.queryByRole('textbox', { name: 'Nuevo límite (S/)' })).not.toBeInTheDocument();
  });

  it('un cliente que no existe dice «No encontramos ese cliente»', async () => {
    preparar();
    servidor.use(http.get(`${BASE}/api/v1/clientes/1`, () => HttpResponse.json({ title: 'Not Found', detail: 'No existe' }, { status: 404 })));
    montar('/clientes/1/credito');
    expect(await screen.findByText('No encontramos ese cliente')).toBeInTheDocument();
  });
});
