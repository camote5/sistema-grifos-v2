import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { delay, http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, montar } from '../../pruebas/arbol';
import { PERIODOS, cuenta, linea, preparar } from '../../pruebas/credito';
import type { Envio } from '../../pruebas/credito';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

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
    const resumen = screen.getByLabelText('Resumen del mes');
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

  it('el resumen del mes es contenido estatico: no es una region viva', async () => {
    preparar();
    montar('/clientes/1/credito');
    await screen.findByLabelText('Resumen del mes');
    expect(screen.queryByRole('status', { name: 'Resumen del mes' })).not.toBeInTheDocument();
  });

  it('cambiar de mes mantiene el selector (con su foco) y la parte baja de la pagina mientras llega el mes nuevo', async () => {
    preparar('ADMIN', { cuenta: { pagos: [] } });
    servidor.use(
      http.get(`${BASE}/api/v1/clientes/1/cuenta`, async ({ request }) => {
        const mes = new URL(request.url).searchParams.get('mes');
        if (mes === '2026-10') await delay(150);
        return HttpResponse.json(cuenta(mes ?? '2026-11'));
      }),
    );
    montar('/clientes/1/credito');
    const selector = await screen.findByRole('combobox', { name: 'Mes' });
    await screen.findByRole('table', { name: 'Pagos del mes' });
    selector.focus();
    await userEvent.setup().selectOptions(selector, '2026-10');
    // El mes nuevo aun no llego: el selector sigue siendo el mismo nodo, con el foco, y las tablas siguen ahi.
    expect(screen.getByRole('combobox', { name: 'Mes' })).toBe(selector);
    expect(selector).toHaveFocus();
    expect(screen.getByRole('table', { name: 'Pagos del mes' })).toBeInTheDocument();
    expect(screen.getByRole('table', { name: 'Cargos a crédito del mes' })).toBeInTheDocument();
    await screen.findByText('Pagado');
    expect(selector).toHaveFocus();
  });

  it('mientras llega el mes nuevo nada afirma ser ese mes con las cifras del anterior; el bloque queda ocupado', async () => {
    preparar('ADMIN', { cuenta: { pagos: [] } });
    servidor.use(
      http.get(`${BASE}/api/v1/clientes/1/cuenta`, async ({ request }) => {
        const mes = new URL(request.url).searchParams.get('mes');
        if (mes === '2026-10') await delay(200);
        return HttpResponse.json(cuenta(mes ?? '2026-11'));
      }),
    );
    // El mes pedido no figura en los periodos: su opcion no puede llevar el estado del mes anterior.
    servidor.use(http.get(`${BASE}/api/v1/clientes/1/periodos`, () => HttpResponse.json([PERIODOS[0]])));
    const enrutador = montar('/clientes/1/credito');
    const selector = await screen.findByRole('combobox', { name: 'Mes' });
    await screen.findByText(/Mes 2026-11:/);
    const bloque = screen.getByRole('table', { name: 'Pagos del mes' }).closest('[data-cuenta]')!;
    expect(bloque).not.toHaveAttribute('aria-busy', 'true');
    // Se pide un mes que no figura en los periodos (por ejemplo desde un enlace).
    await act(() => enrutador.navigate('/clientes/1/credito?mes=2026-10'));
    expect(screen.getByRole('combobox', { name: 'Mes' })).toHaveValue('2026-10');
    // Las cifras que se ven son las de noviembre y asi se rotulan.
    expect(screen.queryByText(/Mes 2026-10:/)).not.toBeInTheDocument();
    expect(screen.getByText(/Mes 2026-11:/)).toBeInTheDocument();
    expect(screen.getByText('Cargando 2026-10…')).toBeInTheDocument();
    expect(bloque).toHaveAttribute('aria-busy', 'true');
    // La opcion del mes pedido no usa el estado del mes anterior.
    expect(within(selector).getByRole('option', { name: '2026-10' })).toBeInTheDocument();
    expect(within(selector).queryByRole('option', { name: '2026-10 · Parcial' })).not.toBeInTheDocument();
    // Llega el mes nuevo: sus cifras, su rotulo y el bloque libre.
    expect(await screen.findByText(/Mes 2026-10:/)).toBeInTheDocument();
    expect(screen.queryByText('Cargando 2026-10…')).not.toBeInTheDocument();
    expect(bloque).not.toHaveAttribute('aria-busy', 'true');
  });

  it('«Volver a clientes» y el cambio de mes conservan la busqueda ?q=', async () => {
    preparar();
    const enrutador = montar('/clientes/1/credito?q=Trans');
    expect(await screen.findByRole('link', { name: 'Volver a clientes' })).toHaveAttribute('href', '/clientes?q=Trans');
    await userEvent.setup().selectOptions(await screen.findByRole('combobox', { name: 'Mes' }), '2026-10');
    await waitFor(() => expect(new URLSearchParams(enrutador.state.location.search).get('mes')).toBe('2026-10'));
    expect(new URLSearchParams(enrutador.state.location.search).get('q')).toBe('Trans');
  });

  it('lo escrito en los formularios no pasa de un cliente a otro (el uuid del pago tampoco)', async () => {
    preparar();
    servidor.use(
      http.get(`${BASE}/api/v1/clientes/2`, () => HttpResponse.json({ ...CLIENTE_2 })),
      http.get(`${BASE}/api/v1/clientes/2/linea`, () => HttpResponse.json(linea())),
      http.get(`${BASE}/api/v1/clientes/2/periodos`, () => HttpResponse.json([])),
      http.get(`${BASE}/api/v1/clientes/2/cuenta`, () => HttpResponse.json(cuenta('2026-11'))),
      http.get(`${BASE}/api/v1/clientes/2/unidades`, () => HttpResponse.json([])),
    );
    const enrutador = montar('/clientes/1/credito');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByRole('textbox', { name: 'Monto (S/)' }), '99');
    await enrutador.navigate('/clientes/2/credito');
    expect(await screen.findByRole('heading', { name: 'Otra SAC' })).toBeInTheDocument();
    expect(screen.getByRole('textbox', { name: 'Monto (S/)' })).toHaveValue('');
  });
});

const CLIENTE_2 = { id: 2, ruc: '20100000002', razonSocial: 'Otra SAC', limiteCredito: 1000, saldoPendiente: 0, disponible: 1000, activo: true, estadoLinea: 'ACTIVA' };
