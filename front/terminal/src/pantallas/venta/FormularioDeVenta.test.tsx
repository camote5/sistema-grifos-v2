import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { BASE, PANEL, RUC_CON_LINEA, cotizacionDe, documentoConLinea, montar, ventaLista } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

type Cuerpo = { items: Array<{ mangueraId: number; importe?: string; galones?: string }> };

/** Monta la venta con caja abierta y una cotización de mentira: lo que se escribe en soles vale lo mismo; en volumen, 20.90 por unidad. */
function formulario(opciones: { panel?: object; documento?: object } = {}) {
  const cuerpos: Cuerpo[] = [];
  ventaLista(opciones.panel ?? PANEL);
  servidor.use(
    http.post(`${BASE}/api/v1/ventas/cotizacion`, async ({ request }) => {
      const cuerpo = (await request.json()) as Cuerpo;
      cuerpos.push(cuerpo);
      const item = cuerpo.items[0]!;
      if (item.importe !== undefined) return HttpResponse.json(cotizacionDe(item.mangueraId, Number(item.importe), 4.785));
      return HttpResponse.json(cotizacionDe(item.mangueraId, 104.5, Number(item.galones)));
    }),
    http.get(`${BASE}/api/v1/clientes/documento/:numero`, ({ params }) =>
      HttpResponse.json(params['numero'] === RUC_CON_LINEA ? (opciones.documento ?? documentoConLinea()) : { numero: params['numero'], valido: true, nombre: 'Juan Pérez', unidades: [] }),
    ),
  );
  montar('/venta');
  return { cuerpos, usuaria: userEvent.setup() };
}

const tecla = (nombre: string) => screen.getByRole('button', { name: nombre });
const teclado = () => within(screen.getByRole('group', { name: 'Teclado numérico' }));

async function escribir(usuaria: ReturnType<typeof userEvent.setup>, texto: string) {
  for (const caracter of texto) await usuaria.click(teclado().getByRole('button', { name: caracter === '.' ? 'Punto decimal' : caracter }));
}

async function elegirRegular(usuaria: ReturnType<typeof userEvent.setup>) {
  await usuaria.click(await screen.findByRole('button', { name: /Regular/ }));
}

describe('FormularioDeVenta · 01 combustible', () => {
  it('muestra una tarjeta por combustible con su precio y su unidad', async () => {
    formulario();
    expect(await screen.findByRole('button', { name: /Regular.*S\/ 20\.90 \/ gal/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /GNV.*S\/ 2\.00 \/ m³/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /GLP.*S\/ 7\.00 \/ gal/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Premium.*S\/ 24\.00 \/ gal/ })).toBeInTheDocument();
  });

  it('elegir un combustible elige su primera manguera y deja cambiarla', async () => {
    const { usuaria } = formulario();
    expect(await screen.findByText('Elige un combustible')).toBeInTheDocument();
    await elegirRegular(usuaria);
    expect(screen.getByRole('button', { name: /Regular/ })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'Manguera 1 · S1' })).toHaveAttribute('aria-pressed', 'true');
    await usuaria.click(screen.getByRole('button', { name: 'Manguera 5 · S2' }));
    expect(screen.getByRole('button', { name: 'Manguera 5 · S2' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'Manguera 1 · S1' })).toHaveAttribute('aria-pressed', 'false');
  });
});

describe('FormularioDeVenta · 02 monto y cotización', () => {
  it('pide la cotización una sola vez tras escribir «100» y el botón muestra su total', async () => {
    const { cuerpos, usuaria } = formulario();
    await elegirRegular(usuaria);
    await escribir(usuaria, '100');
    expect(await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' })).toBeEnabled();
    expect(cuerpos).toEqual([{ items: [{ mangueraId: 11, importe: '100.00' }] }]);
    expect(screen.getByText('4.785 gal')).toBeInTheDocument();
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('S/ 100');
  });

  it('mientras llega la cotización dice «Calculando…» y el botón sigue deshabilitado', async () => {
    const { usuaria } = formulario();
    await elegirRegular(usuaria);
    await escribir(usuaria, '5');
    expect(screen.getByText('Calculando…')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
    await screen.findByText('4.785 gal');
  });

  it('en «Volumen» envía los galones como texto con 3 decimales y muestra el importe equivalente', async () => {
    const { cuerpos, usuaria } = formulario();
    await elegirRegular(usuaria);
    await usuaria.click(screen.getByRole('button', { name: 'Volumen' }));
    await escribir(usuaria, '5');
    expect(await screen.findByRole('button', { name: 'Generar venta · S/ 104.50' })).toBeEnabled();
    expect(cuerpos).toEqual([{ items: [{ mangueraId: 11, galones: '5.000' }] }]);
    expect(screen.getByText('S/ 104.50', { selector: 'strong' })).toBeInTheDocument();
  });

  it('cambiar de modo vacía la entrada y deshabilita la venta', async () => {
    const { usuaria } = formulario();
    await elegirRegular(usuaria);
    await escribir(usuaria, '100');
    await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' });
    await usuaria.click(screen.getByRole('button', { name: 'Volumen' }));
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('0 gal');
  });

  it('los atajos «S/ 50» y «S/ 100» escriben el monto', async () => {
    const { cuerpos, usuaria } = formulario();
    await elegirRegular(usuaria);
    await usuaria.click(screen.getByRole('button', { name: 'S/ 50' }));
    await waitFor(() => expect(cuerpos).toHaveLength(1));
    expect(cuerpos[0]!.items[0]!.importe).toBe('50.00');
    await usuaria.click(screen.getByRole('button', { name: 'S/ 100' }));
    await waitFor(() => expect(cuerpos).toHaveLength(2));
    expect(cuerpos[1]!.items[0]!.importe).toBe('100.00');
  });

  it('«Tanque lleno» pasa a «Volumen», vacía la entrada y pide escribir lo que marcó el surtidor', async () => {
    const { usuaria } = formulario();
    await elegirRegular(usuaria);
    await escribir(usuaria, '80');
    await usuaria.click(screen.getByRole('button', { name: 'Tanque lleno' }));
    expect(screen.getByRole('button', { name: 'Volumen' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByText('Escribe lo que marcó el surtidor')).toBeInTheDocument();
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('0 gal');
    await escribir(usuaria, '7');
    expect(screen.queryByText('Escribe lo que marcó el surtidor')).not.toBeInTheDocument();
  });

  it('«Punto decimal», «Borrar» y el teclado físico escriben igual que el táctil', async () => {
    const { usuaria } = formulario();
    await elegirRegular(usuaria);
    await escribir(usuaria, '12.5');
    await usuaria.click(teclado().getByRole('button', { name: 'Borrar' }));
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('S/ 12.');
    await usuaria.keyboard('3');
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('S/ 12.3');
    await usuaria.keyboard('{Backspace}');
    await usuaria.keyboard(',');
    await usuaria.keyboard('7');
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('S/ 12.7');
  });

  it('si la cotización falla muestra el mensaje de la API y no deja vender', async () => {
    const { usuaria } = formulario();
    servidor.use(
      http.post(`${BASE}/api/v1/ventas/cotizacion`, () =>
        HttpResponse.json({ title: 'Regla de negocio', status: 422, detail: 'La manguera 1 del surtidor S1 está fuera de servicio' }, { status: 422 }),
      ),
    );
    await elegirRegular(usuaria);
    await escribir(usuaria, '100');
    expect(await screen.findByText('La manguera 1 del surtidor S1 está fuera de servicio')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
  });

  it('con la estación bloqueada no se puede vender', async () => {
    const { usuaria } = formulario({ panel: { ...PANEL, estacionBloqueada: true, bloqueoMotivo: 'Cierre' } });
    await elegirRegular(usuaria);
    expect(teclado().getByRole('button', { name: '1' })).toBeDisabled();
    await usuaria.click(screen.getByRole('button', { name: 'S/ 100' }));
    await screen.findByText('4.785 gal');
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
  });
});

describe('FormularioDeVenta · 03 medio de pago y 04 comprobante', () => {
  it('Crédito está deshabilitado con Boleta y dice «Solo factura con línea»', async () => {
    formulario();
    const credito = await screen.findByRole('button', { name: /Crédito/ });
    expect(credito).toBeDisabled();
    expect(within(credito).getByText('Solo factura con línea')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Efectivo' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('con Factura y un RUC con línea activa, Crédito se habilita y muestra nombre y disponible', async () => {
    const { usuaria } = formulario();
    await usuaria.click(await screen.findByRole('button', { name: 'Factura' }));
    await usuaria.type(screen.getByLabelText('RUC del cliente'), RUC_CON_LINEA);
    expect(await screen.findByText('Transportes Andes SAC')).toBeInTheDocument();
    const credito = screen.getByRole('button', { name: /Crédito/ });
    await waitFor(() => expect(credito).toBeEnabled());
    await usuaria.click(credito);
    expect(credito).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByText('Disponible S/ 1,500.50')).toBeInTheDocument();
  });

  it('elegir Boleta con Crédito elegido vuelve a Efectivo', async () => {
    const { usuaria } = formulario();
    await usuaria.click(await screen.findByRole('button', { name: 'Factura' }));
    await usuaria.type(screen.getByLabelText('RUC del cliente'), RUC_CON_LINEA);
    await waitFor(() => expect(screen.getByRole('button', { name: /Crédito/ })).toBeEnabled());
    await usuaria.click(screen.getByRole('button', { name: /Crédito/ }));
    await usuaria.click(screen.getByRole('button', { name: 'Boleta' }));
    expect(screen.getByRole('button', { name: 'Efectivo' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: /Crédito/ })).toBeDisabled();
  });

  it('con la línea suspendida Crédito queda deshabilitado y se dice el estado y el motivo', async () => {
    const { usuaria } = formulario({ documento: documentoConLinea({ lineaEstado: 'SUSPENDIDA', lineaMotivo: 'Deuda vencida' }) });
    await usuaria.click(await screen.findByRole('button', { name: 'Factura' }));
    await usuaria.type(screen.getByLabelText('RUC del cliente'), RUC_CON_LINEA);
    expect(await screen.findByText('Línea de crédito suspendida: Deuda vencida')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Crédito/ })).toBeDisabled();
  });

  it('una factura sin RUC completo no habilita «Generar venta»', async () => {
    const { usuaria } = formulario();
    await elegirRegular(usuaria);
    await escribir(usuaria, '100');
    await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' });
    await usuaria.click(screen.getByRole('button', { name: 'Factura' }));
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
    await usuaria.type(screen.getByLabelText('RUC del cliente'), '2013131295');
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
    await usuaria.type(screen.getByLabelText('RUC del cliente'), '5');
    await waitFor(() => expect(screen.getByRole('button', { name: /Generar venta/ })).toBeEnabled());
  });

  it('la boleta lleva DNI opcional: con 5 dígitos no se vende y con 8 se consulta el nombre', async () => {
    const { usuaria } = formulario();
    await elegirRegular(usuaria);
    await escribir(usuaria, '100');
    await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' });
    await usuaria.type(screen.getByLabelText('DNI del cliente (opcional)'), '12345');
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
    await usuaria.type(screen.getByLabelText('DNI del cliente (opcional)'), '678');
    expect(await screen.findByText('Juan Pérez')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('button', { name: /Generar venta/ })).toBeEnabled());
  });

  it('con crédito exige placa y kilometraje', async () => {
    const { usuaria } = formulario();
    await elegirRegular(usuaria);
    await escribir(usuaria, '100');
    await usuaria.click(screen.getByRole('button', { name: 'Factura' }));
    await usuaria.type(screen.getByLabelText('RUC del cliente'), RUC_CON_LINEA);
    await waitFor(() => expect(screen.getByRole('button', { name: /Crédito/ })).toBeEnabled());
    await usuaria.click(screen.getByRole('button', { name: /Crédito/ }));
    const generar = await screen.findByRole('button', { name: /Generar venta · S\/ 100\.00/ });
    expect(generar).toBeDisabled();
    await usuaria.selectOptions(screen.getByLabelText('Placa'), 'ABC-123');
    expect(generar).toBeDisabled();
    await usuaria.type(screen.getByLabelText('Kilometraje'), '0');
    expect(generar).toBeDisabled();
    await usuaria.clear(screen.getByLabelText('Kilometraje'));
    await usuaria.type(screen.getByLabelText('Kilometraje'), '45210');
    expect(generar).toBeEnabled();
  });

  it('un cliente sin unidades activas avisa y no permite vender a crédito', async () => {
    const { usuaria } = formulario({ documento: documentoConLinea({ unidades: [] }) });
    await elegirRegular(usuaria);
    await escribir(usuaria, '100');
    await usuaria.click(screen.getByRole('button', { name: 'Factura' }));
    await usuaria.type(screen.getByLabelText('RUC del cliente'), RUC_CON_LINEA);
    await waitFor(() => expect(screen.getByRole('button', { name: /Crédito/ })).toBeEnabled());
    await usuaria.click(screen.getByRole('button', { name: /Crédito/ }));
    expect(await screen.findByText('Este cliente no tiene unidades activas; no se puede vender a crédito')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
  });

  it('sin crédito disponible avisa antes de enviar', async () => {
    const { usuaria } = formulario({ documento: documentoConLinea({ creditoDisponible: 0 }) });
    await elegirRegular(usuaria);
    await escribir(usuaria, '100');
    await usuaria.click(screen.getByRole('button', { name: 'Factura' }));
    await usuaria.type(screen.getByLabelText('RUC del cliente'), RUC_CON_LINEA);
    await waitFor(() => expect(screen.getByRole('button', { name: /Crédito/ })).toBeEnabled());
    await usuaria.click(screen.getByRole('button', { name: /Crédito/ }));
    expect(await screen.findByText('Disponible S/ 0.00')).toBeInTheDocument();
    expect(screen.getByText('Este cliente no tiene crédito disponible')).toBeInTheDocument();
    await usuaria.selectOptions(screen.getByLabelText('Placa'), 'ABC-123');
    await usuaria.type(screen.getByLabelText('Kilometraje'), '100');
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
  });
});

describe('FormularioDeVenta · envío sin duplicar', () => {
  const VENTA_REGISTRADA = { id: 31, uuid: 'x', total: 100, estado: 'EMITIDA', comprobante: { numeroCompleto: 'B001-00000007' } };

  /** Lista para vender S/ 100 de Regular; `respuestas` decide qué contesta cada POST /ventas (por orden). */
  async function prepararVenta(respuestas: Array<'ok' | 'red' | 'rechazo'> = ['ok']) {
    const cuerpos: Array<Record<string, unknown>> = [];
    const cola = [...respuestas];
    const montada = formulario();
    servidor.use(
      http.post(`${BASE}/api/v1/ventas`, async ({ request }) => {
        cuerpos.push((await request.json()) as Record<string, unknown>);
        const siguiente = cola.shift() ?? 'ok';
        if (siguiente === 'red') return HttpResponse.error();
        if (siguiente === 'rechazo') {
          return HttpResponse.json({ title: 'Regla de negocio', status: 422, detail: 'Abre tu caja antes de vender' }, { status: 422 });
        }
        return HttpResponse.json(VENTA_REGISTRADA, { status: 201 });
      }),
    );
    await elegirRegular(montada.usuaria);
    await escribir(montada.usuaria, '100');
    await screen.findByRole('button', { name: 'Generar venta · S/ 100.00' });
    return { ...montada, cuerpos };
  }

  it('envía uuid, items, comprobante y el pago por el total de la cotización, todo como texto', async () => {
    const { cuerpos, usuaria } = await prepararVenta();
    await usuaria.click(screen.getByRole('button', { name: 'Tarjeta' }));
    await usuaria.click(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' }));
    await screen.findByText('Venta registrada · B001-00000007 · S/ 100.00');
    expect(cuerpos).toEqual([
      { uuid: expect.stringMatching(/^[0-9a-f-]{36}$/), items: [{ mangueraId: 11, importe: '100.00' }], comprobante: 'BOLETA', pagos: [{ medio: 'TARJETA', monto: '100' }] },
    ]);
  });

  it('un doble toque o un Enter repetido envían una sola petición', async () => {
    const { cuerpos, usuaria } = await prepararVenta();
    await usuaria.dblClick(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' }));
    await screen.findByText('Venta registrada · B001-00000007 · S/ 100.00');
    expect(cuerpos).toHaveLength(1);
    await usuaria.click(screen.getByRole('button', { name: 'S/ 50' }));
    await screen.findByRole('button', { name: /Generar venta · S\/ 50\.00/ });
  });

  it('Enter en el teclado físico genera la venta, y repetido no la duplica', async () => {
    const { cuerpos, usuaria } = await prepararVenta();
    // Con el foco en una tecla, Enter la pulsaría; con un teclado físico el foco está en la página.
    act(() => (document.activeElement as HTMLElement).blur());
    await usuaria.keyboard('{Enter}{Enter}');
    await screen.findByText('Venta registrada · B001-00000007 · S/ 100.00');
    expect(cuerpos).toHaveLength(1);
  });

  it('al registrarse anuncia el resultado en una región en vivo y el formulario vuelve al inicio con el mismo combustible y manguera', async () => {
    const { usuaria } = await prepararVenta();
    await usuaria.click(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' }));
    const resultado = await screen.findByText('Venta registrada · B001-00000007 · S/ 100.00');
    expect(resultado).toHaveAttribute('aria-live', 'polite');
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('S/ 0');
    expect(screen.getByRole('button', { name: /Regular/ })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'Manguera 1 · S1' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'Generar venta' })).toBeDisabled();
  });

  it('con la red cortada deja la venta «por confirmar» con el texto del prototipo, bloquea el botón y reintenta sola', async () => {
    const { cuerpos, usuaria } = await prepararVenta(['red', 'ok']);
    await usuaria.click(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' }));
    const aviso = await screen.findByText(/Se cortó la red al registrar S\/ 100\.00 de Regular/);
    expect(aviso.closest('[role="status"]')).toHaveTextContent(
      'Venta por confirmar. Se cortó la red al registrar S/ 100.00 de Regular. Se reintenta con la misma clave (intento 2 de 5), así que no se cobra dos veces. No entregues el comprobante todavía.',
    );
    expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
    await screen.findByText('Venta registrada · B001-00000007 · S/ 100.00', undefined, { timeout: 3_000 });
    expect(cuerpos).toHaveLength(2);
    expect(cuerpos[1]!['uuid']).toBe(cuerpos[0]!['uuid']);
    expect(screen.queryByText(/Venta por confirmar/)).not.toBeInTheDocument();
  });

  it('un rechazo de la API muestra su mensaje y deja volver a intentar con los datos escritos', async () => {
    const { usuaria } = await prepararVenta(['rechazo', 'ok']);
    await usuaria.click(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Abre tu caja antes de vender');
    expect(screen.getByRole('status', { name: 'Monto' })).toHaveTextContent('S/ 100');
    await usuaria.click(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' }));
    await screen.findByText('Venta registrada · B001-00000007 · S/ 100.00');
  });

  it('sin conexión avisa con el texto del prototipo y no deja generar', async () => {
    const { usuaria } = await prepararVenta();
    Object.defineProperty(navigator, 'onLine', { value: false, configurable: true });
    try {
      act(() => void window.dispatchEvent(new Event('offline')));
      expect(await screen.findByRole('alert')).toHaveTextContent('Sin conexión con el servidor. No se pueden registrar ventas hasta que vuelva la conexión.');
      expect(screen.getByRole('button', { name: /Generar venta/ })).toBeDisabled();
      await usuaria.keyboard('{Enter}');
    } finally {
      Object.defineProperty(navigator, 'onLine', { value: true, configurable: true });
      act(() => void window.dispatchEvent(new Event('online')));
    }
    await waitFor(() => expect(screen.getByRole('button', { name: /Generar venta/ })).toBeEnabled());
  });

  it('una venta a crédito manda el cliente, la unidad y el kilometraje, sin repetir el cliente del comprobante', async () => {
    const { cuerpos, usuaria } = await prepararVenta();
    await usuaria.click(screen.getByRole('button', { name: 'Factura' }));
    await usuaria.type(screen.getByLabelText('RUC del cliente'), RUC_CON_LINEA);
    await waitFor(() => expect(screen.getByRole('button', { name: /Crédito/ })).toBeEnabled());
    await usuaria.click(screen.getByRole('button', { name: /Crédito/ }));
    await usuaria.selectOptions(screen.getByLabelText('Placa'), 'XYZ-987');
    await usuaria.type(screen.getByLabelText('Kilometraje'), '45210');
    await usuaria.click(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' }));
    await screen.findByText('Venta registrada · B001-00000007 · S/ 100.00');
    expect(cuerpos[0]).toMatchObject({ comprobante: 'FACTURA', clienteCreditoId: 9, unidadId: 22, kilometraje: 45210, pagos: [{ medio: 'CREDITO', monto: '100' }] });
    expect(cuerpos[0]).not.toHaveProperty('cliente');
  });

  it('una factura al contado manda el RUC y el nombre que dijo la API', async () => {
    const { cuerpos, usuaria } = await prepararVenta();
    await usuaria.click(screen.getByRole('button', { name: 'Factura' }));
    await usuaria.type(screen.getByLabelText('RUC del cliente'), RUC_CON_LINEA);
    await screen.findByText('Transportes Andes SAC');
    await usuaria.click(screen.getByRole('button', { name: 'Generar venta · S/ 100.00' }));
    await screen.findByText('Venta registrada · B001-00000007 · S/ 100.00');
    expect(cuerpos[0]).toMatchObject({ comprobante: 'FACTURA', cliente: { tipoDocumento: 'RUC', numero: RUC_CON_LINEA, nombre: 'Transportes Andes SAC' }, pagos: [{ medio: 'EFECTIVO', monto: '100' }] });
  });
});
