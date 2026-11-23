import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { onlineManager } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

type Comprobante = Record<string, unknown> & { id: number };

const relleno = (n: number) => String(n).padStart(8, '0');

// Dinero como número JSON, igual que la API real.
function comprobante(id: number, sobrescribir: Record<string, unknown> = {}): Comprobante {
  return {
    id,
    ventaId: id + 1000,
    tipo: '03',
    tipoDescripcion: 'Boleta',
    serie: 'B001',
    numero: id,
    numeroCompleto: `B001-${relleno(id)}`,
    fechaEmision: '2026-11-22T19:05:00Z',
    clienteNombre: `Cliente ${id}`,
    total: 82.5,
    estado: 'ACEPTADO',
    ...sobrescribir,
  };
}

function lote(cantidad: number): Comprobante[] {
  // Los más nuevos primero, como la API.
  return Array.from({ length: cantidad }, (_, i) => comprobante(cantidad - i));
}

const ENVIOS = {
  enCola: 2,
  colaDesde: '2026-11-22T18:00:00Z',
  enDuda: 1,
  sinFirmar: 0,
  vencenPronto: [{ id: 5 }, { id: 6 }, { id: 7 }],
  vencidos: [],
  rechazadosRecientes: [],
  rechazadosSinResolver: 4,
};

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

type Servidor = {
  /** Parámetros de cada GET a la lista, en orden. */
  listas: URLSearchParams[];
  envios: { cuenta: number };
  comprobantes: Comprobante[];
};

/** Sesión del rol dado, lista paginada con cursor (el desplazamiento) y envíos. */
function preparar(comprobantes: Comprobante[], rol = 'ADMIN', enVivo = false): Servidor {
  const estado: Servidor = { listas: [], envios: { cuenta: 0 }, comprobantes };
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () =>
      enVivo ? HttpResponse.json({ ticket: 't' }) : new HttpResponse(null, { status: 503 }),
    ),
    http.get(`${BASE}/api/v1/monitoreo/estaciones`, () => HttpResponse.json([])),
    http.get(`${BASE}/api/v1/comprobantes/envios`, () => {
      estado.envios.cuenta += 1;
      return HttpResponse.json(ENVIOS);
    }),
    http.get(`${BASE}/api/v1/comprobantes`, ({ request }) => {
      const parametros = new URL(request.url).searchParams;
      estado.listas.push(parametros);
      const numero = parametros.get('numero');
      if (numero) {
        return HttpResponse.json(estado.comprobantes.filter((c) => String(c.numeroCompleto).includes(numero)));
      }
      const estadoPedido = parametros.get('estado');
      const todos = estado.comprobantes.filter((c) => !estadoPedido || c.estado === estadoPedido);
      const limite = Number(parametros.get('limite'));
      const desde = Number(parametros.get('antesDe') ?? 0);
      const pagina = todos.slice(desde, desde + limite);
      const cabeceras: Record<string, string> = {};
      if (desde + limite < todos.length) cabeceras['X-Siguiente'] = String(desde + limite);
      return HttpResponse.json(pagina, { headers: cabeceras });
    }),
  );
  return estado;
}

const filasDeDatos = () => screen.getAllByRole('row').slice(1);
const idsEnPantalla = () => filasDeDatos().map((fila) => within(fila).getAllByRole('cell')[0]!.textContent);

describe('Comprobantes', () => {
  beforeEach(() => {
    fingirPantalla(true);
    FuenteFalsa.todas = [];
  });
  afterEach(() => vi.unstubAllGlobals());

  it('pide 50 con fecha y limite, carga 50 anteriores sin repetir y al llegar a 120 el boton desaparece', async () => {
    const api = preparar(lote(120));
    montar('/comprobantes');

    expect(await screen.findByRole('heading', { level: 1, name: 'Comprobantes' })).toBeInTheDocument();
    await waitFor(() => expect(filasDeDatos()).toHaveLength(50));
    const primera = api.listas[0]!;
    expect(primera.get('limite')).toBe('50');
    expect(primera.get('fecha')).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(primera.get('antesDe')).toBeNull();

    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Cargar 50 anteriores' }));
    await waitFor(() => expect(filasDeDatos()).toHaveLength(100));
    // La segunda parte lleva el cursor y la misma fecha (contrato de la API).
    const segunda = api.listas[1]!;
    expect(segunda.get('antesDe')).toBe('50');
    expect(segunda.get('fecha')).toBe(primera.get('fecha'));
    expect(segunda.get('limite')).toBe('50');
    expect(new Set(idsEnPantalla()).size).toBe(100);

    await usuario.click(screen.getByRole('button', { name: 'Cargar 50 anteriores' }));
    await waitFor(() => expect(filasDeDatos()).toHaveLength(120));
    expect(new Set(idsEnPantalla()).size).toBe(120);
    expect(screen.queryByRole('button', { name: 'Cargar 50 anteriores' })).not.toBeInTheDocument();
  });

  it('muestra numero, fecha, cliente, total, estado con texto y los conteos de envios', async () => {
    preparar([comprobante(1), comprobante(2, { estado: 'RECHAZADO', total: 10 })]);
    montar('/comprobantes');

    const tabla = await screen.findByRole('table', { name: 'Comprobantes' });
    const fila = within(tabla).getByRole('row', { name: /B001-00000001/ });
    expect(within(fila).getByText('Cliente 1')).toBeInTheDocument();
    expect(within(fila).getByText('S/ 82.50')).toBeInTheDocument();
    expect(within(fila).getByText('22/11/2026 14:05')).toBeInTheDocument();
    expect(within(fila).getByText('Aceptado')).toBeInTheDocument();
    expect(within(within(tabla).getByRole('row', { name: /B001-00000002/ })).getByText('Rechazado')).toBeInTheDocument();

    const conteos = await screen.findByRole('region', { name: 'Envíos a SUNAT' });
    expect(await within(conteos).findByText('En cola')).toBeInTheDocument();
    expect(within(conteos).getByText('En cola').nextElementSibling).toHaveTextContent('2');
    expect(within(conteos).getByText('En duda').nextElementSibling).toHaveTextContent('1');
    expect(within(conteos).getByText('Vencen pronto').nextElementSibling).toHaveTextContent('3');
    expect(within(conteos).getByText('Rechazados sin resolver').nextElementSibling).toHaveTextContent('4');
  });

  it('cambiar el estado actualiza la URL y vuelve a pedir desde la primera pagina', async () => {
    const api = preparar([comprobante(3), comprobante(2, { estado: 'RECHAZADO' }), comprobante(1)]);
    const enrutador = montar('/comprobantes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(3));

    await userEvent.setup().selectOptions(screen.getByLabelText('Estado'), 'Rechazado');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(1));
    expect(new URLSearchParams(enrutador.state.location.search).get('estado')).toBe('RECHAZADO');
    expect(api.listas.at(-1)!.get('estado')).toBe('RECHAZADO');
    expect(api.listas.at(-1)!.get('antesDe')).toBeNull();
  });

  it('los filtros de la URL llenan el formulario y el tipo se envia con su codigo', async () => {
    const api = preparar([comprobante(1)]);
    montar('/comprobantes?fecha=2026-11-20&estado=ACEPTADO&tipo=01');
    await waitFor(() => expect(api.listas.length).toBeGreaterThan(0));
    expect(screen.getByLabelText('Fecha')).toHaveValue('2026-11-20');
    expect(screen.getByLabelText('Estado')).toHaveValue('ACEPTADO');
    expect(screen.getByLabelText('Tipo')).toHaveValue('01');
    const pedido = api.listas[0]!;
    expect([pedido.get('fecha'), pedido.get('estado'), pedido.get('tipo')]).toEqual(['2026-11-20', 'ACEPTADO', '01']);

    await userEvent.setup().selectOptions(screen.getByLabelText('Tipo'), 'Nota de crédito');
    await waitFor(() => expect(api.listas.at(-1)!.get('tipo')).toBe('07'));
  });

  it('con numero busca directo, sin pagina ni boton de cargar anteriores', async () => {
    const api = preparar(lote(60));
    const enrutador = montar('/comprobantes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(50));

    const usuario = userEvent.setup();
    await usuario.type(screen.getByLabelText('Número'), 'B001-00000007{Enter}');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(1));
    expect(new URLSearchParams(enrutador.state.location.search).get('numero')).toBe('B001-00000007');
    expect(api.listas.at(-1)!.get('numero')).toBe('B001-00000007');
    expect(api.listas.at(-1)!.get('limite')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Cargar 50 anteriores' })).not.toBeInTheDocument();
  });

  it('3 eventos venta suman "3 nuevos · mostrar" sin tocar las filas hasta que se toca; entonces vuelve a la primera pagina', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const api = preparar(lote(70), 'ADMIN', true);
    montar('/comprobantes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(50));
    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Cargar 50 anteriores' }));
    await waitFor(() => expect(filasDeDatos()).toHaveLength(70));
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open');
    expect(await screen.findByText('En vivo')).toBeInTheDocument();

    const pedidosAntes = api.listas.length;
    const antes = idsEnPantalla();
    FuenteFalsa.todas[0]!.emitir('venta');
    FuenteFalsa.todas[0]!.emitir('venta');
    FuenteFalsa.todas[0]!.emitir('comprobante');
    const boton = await screen.findByRole('button', { name: '3 nuevos · mostrar' });
    expect(idsEnPantalla()).toEqual(antes);
    expect(api.listas).toHaveLength(pedidosAntes);
    expect(screen.queryByRole('button', { name: 'Actualizar' })).not.toBeInTheDocument();

    await usuario.click(boton);
    await waitFor(() => expect(filasDeDatos()).toHaveLength(50));
    expect(api.listas.length).toBe(pedidosAntes + 1);
    expect(api.listas.at(-1)!.get('antesDe')).toBeNull();
    expect(screen.queryByRole('button', { name: /nuevos? · mostrar/ })).not.toBeInTheDocument();
  });

  it('sin conexion en vivo ofrece Actualizar en vez del contador', async () => {
    const api = preparar(lote(3));
    montar('/comprobantes');
    const actualizar = await screen.findByRole('button', { name: 'Actualizar' });
    await waitFor(() => expect(filasDeDatos()).toHaveLength(3));
    const antes = api.listas.length;
    await userEvent.setup().click(actualizar);
    await waitFor(() => expect(api.listas.length).toBe(antes + 1));
  });

  it('DUENO no ve Reintentar ni Anular pero si XML y CDR', async () => {
    preparar([comprobante(2), comprobante(1, { estado: 'PENDIENTE' })], 'DUENO');
    montar('/comprobantes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(2));
    expect(screen.queryByRole('button', { name: /^Reintentar/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Anular/ })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'XML B001-00000002' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'CDR B001-00000002' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'CDR B001-00000001' })).not.toBeInTheDocument();
  });

  it('CDR solo donde SUNAT ya respondio (aceptado, observado, rechazado) o hay enlace; XML siempre', async () => {
    preparar([
      comprobante(1, { estado: 'PENDIENTE' }),
      comprobante(2, { estado: 'ENVIADO' }),
      comprobante(3, { estado: 'ACEPTADO' }),
      comprobante(4, { estado: 'OBSERVADO' }),
      comprobante(5, { estado: 'RECHAZADO' }),
      comprobante(6, { estado: 'ANULADO' }),
      comprobante(7, { estado: 'PENDIENTE', enlaceCdr: 'https://pse.example/cdr/7' }),
    ]);
    montar('/comprobantes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(7));
    const botones = (n: number) =>
      within(screen.getByRole('row', { name: new RegExp(`B001-${relleno(n)}`) }))
        .queryAllByRole('button')
        .map((b) => b.getAttribute('aria-label'))
        .filter((e) => /^(XML|CDR)/.test(e ?? ''));
    expect(botones(1)).toEqual(['XML B001-00000001']);
    expect(botones(2)).toEqual(['XML B001-00000002']);
    expect(botones(3)).toEqual(['XML B001-00000003', 'CDR B001-00000003']);
    expect(botones(4)).toEqual(['XML B001-00000004', 'CDR B001-00000004']);
    expect(botones(5)).toEqual(['XML B001-00000005', 'CDR B001-00000005']);
    expect(botones(7)).toEqual(['XML B001-00000007', 'CDR B001-00000007']);
  });

  it('al volver la conexion no se vuelve a pedir la lista', async () => {
    const api = preparar(lote(3));
    montar('/comprobantes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(3));
    const antes = api.listas.length;
    // La consulta ya está vencida (staleTime 10 s): sin la opción, reconectar la volvería a pedir.
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 60_000 });
    try {
      onlineManager.setOnline(false);
      onlineManager.setOnline(true);
      await new Promise((r) => setTimeout(r, 300));
      expect(api.listas.length).toBe(antes);
    } finally {
      vi.useRealTimers();
    }
  });

  it('ADMIN: Reintentar solo en cola; Anular solo en aceptados u observados y no en notas de credito', async () => {
    preparar([
      comprobante(1, { estado: 'PENDIENTE' }),
      comprobante(2, { estado: 'ENVIADO' }),
      comprobante(3, { estado: 'ACEPTADO' }),
      comprobante(4, { estado: 'OBSERVADO' }),
      comprobante(5, { estado: 'RECHAZADO' }),
      comprobante(6, { estado: 'ANULADO' }),
      comprobante(7, { estado: 'ACEPTADO', tipo: '07', tipoDescripcion: 'Nota de crédito' }),
    ]);
    montar('/comprobantes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(7));
    const botones = (n: number) =>
      within(screen.getByRole('row', { name: new RegExp(`B001-${relleno(n)}`) }))
        .queryAllByRole('button')
        .map((b) => b.getAttribute('aria-label'))
        .filter((e) => /^(Reintentar|Anular)/.test(e ?? ''));
    expect(botones(1)).toEqual(['Reintentar B001-00000001']);
    expect(botones(2)).toEqual(['Reintentar B001-00000002']);
    expect(botones(3)).toEqual(['Anular B001-00000003']);
    expect(botones(4)).toEqual(['Anular B001-00000004']);
    expect(botones(5)).toEqual([]);
    expect(botones(6)).toEqual([]);
    expect(botones(7)).toEqual([]);
  });

  it('reintentar actualiza solo esa fila (la tabla no se reinicia: sigue con 60 filas) y vuelve a pedir los envios', async () => {
    // El 60 es el más nuevo (primero) y hay una segunda página.
    const api = preparar([comprobante(60, { estado: 'PENDIENTE' }), ...lote(59)]);
    let cuerpoPedido = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/comprobantes/60/reintentar`, () => {
        cuerpoPedido += 1;
        return HttpResponse.json(comprobante(60, { estado: 'ENVIADO' }));
      }),
    );
    montar('/comprobantes');
    await waitFor(() => expect(filasDeDatos()).toHaveLength(50));
    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Cargar 50 anteriores' }));
    await waitFor(() => expect(filasDeDatos()).toHaveLength(60));
    await waitFor(() => expect(api.envios.cuenta).toBeGreaterThan(0));
    const listasAntes = api.listas.length;
    const enviosAntes = api.envios.cuenta;

    const fila = screen.getByRole('row', { name: /B001-00000060/ });
    expect(within(fila).getByText('Pendiente')).toBeInTheDocument();
    await usuario.click(within(fila).getByRole('button', { name: 'Reintentar B001-00000060' }));

    await waitFor(() =>
      expect(within(screen.getByRole('row', { name: /B001-00000060/ })).getByText('Enviado')).toBeInTheDocument(),
    );
    expect(cuerpoPedido).toBe(1);
    expect(filasDeDatos()).toHaveLength(60);
    expect(api.listas).toHaveLength(listasAntes);
    await waitFor(() => expect(api.envios.cuenta).toBeGreaterThan(enviosAntes));
  });

  it('reintentar muestra el 422 de la API', async () => {
    preparar([comprobante(1, { estado: 'ENVIADO' })]);
    servidor.use(
      http.post(`${BASE}/api/v1/comprobantes/1/reintentar`, () =>
        HttpResponse.json(
          { title: 'Regla de negocio', detail: 'El comprobante B001-00000001 se está enviando a SUNAT ahora; espera unos segundos' },
          { status: 422 },
        ),
      ),
    );
    montar('/comprobantes');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Reintentar B001-00000001' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('se está enviando a SUNAT ahora');
  });

  it('anular envia {motivo, descripcion}, muestra el 422 en el dialogo y al lograrlo actualiza la fila', async () => {
    preparar([comprobante(3, { tipo: '01', tipoDescripcion: 'Factura', serie: 'F001', numeroCompleto: 'F001-00000003' })]);
    const cuerpos: unknown[] = [];
    let intento = 0;
    let original: Comprobante = comprobante(3, {
      tipo: '01',
      serie: 'F001',
      numeroCompleto: 'F001-00000003',
    });
    servidor.use(
      http.post(`${BASE}/api/v1/comprobantes/3/nota-credito`, async ({ request }) => {
        cuerpos.push(await request.json());
        intento += 1;
        if (intento === 1) {
          return HttpResponse.json(
            { title: 'Conflicto', detail: 'No hay serie de notas de crédito activa' },
            { status: 422 },
          );
        }
        original = { ...original, estado: 'ANULADO' };
        return HttpResponse.json(comprobante(9, { tipo: '07', estado: 'PENDIENTE' }), { status: 201 });
      }),
      http.get(`${BASE}/api/v1/comprobantes/3`, () => HttpResponse.json(original)),
    );
    montar('/comprobantes');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Anular F001-00000003' }));

    const dialogo = await screen.findByRole('dialog', { name: 'Anular F001-00000003' });
    // Factura: el motivo 02 (error en el RUC) está disponible.
    const motivo = within(dialogo).getByLabelText('Motivo');
    expect(within(dialogo).getByRole('option', { name: '02 Error en el RUC' })).toBeEnabled();
    await usuario.selectOptions(motivo, '02');
    // La descripción es obligatoria.
    await usuario.click(within(dialogo).getByRole('button', { name: 'Anular comprobante' }));
    expect(await within(dialogo).findByText('La descripción es obligatoria')).toBeInTheDocument();
    expect(cuerpos).toHaveLength(0);

    await usuario.type(within(dialogo).getByLabelText('Descripción'), 'RUC mal digitado');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Anular comprobante' }));
    expect(await within(dialogo).findByText('No hay serie de notas de crédito activa')).toBeInTheDocument();
    expect(cuerpos).toEqual([{ motivo: '02', descripcion: 'RUC mal digitado' }]);
    expect(screen.getByRole('dialog', { name: 'Anular F001-00000003' })).toBeInTheDocument();

    await usuario.click(within(dialogo).getByRole('button', { name: 'Anular comprobante' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(cuerpos).toHaveLength(2);
    const fila = screen.getByRole('row', { name: /F001-00000003/ });
    await waitFor(() => expect(within(fila).getByText('Anulado')).toBeInTheDocument());
    expect(within(fila).queryByRole('button', { name: /^Anular/ })).not.toBeInTheDocument();
  });

  it('en una boleta el motivo 02 esta deshabilitado', async () => {
    preparar([comprobante(1)]);
    montar('/comprobantes');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Anular B001-00000001' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Anular B001-00000001' });
    expect(within(dialogo).getByRole('option', { name: '02 Error en el RUC' })).toBeDisabled();
    expect(within(dialogo).getByRole('option', { name: '01 Anulación' })).toBeEnabled();
  });

  it('XML: descarga con la peticion autenticada, un Blob y un enlace con download', async () => {
    preparar([comprobante(1)], 'DUENO');
    let cabecera: string | null = null;
    servidor.use(
      http.get(`${BASE}/api/v1/comprobantes/1/xml`, ({ request }) => {
        cabecera = request.headers.get('Authorization');
        return new HttpResponse('<xml/>', {
          headers: {
            'Content-Type': 'application/xml',
            'Content-Disposition': 'attachment; filename="20123456789-03-B001-00000001.xml"',
          },
        });
      }),
    );
    const crear = vi.fn(() => 'blob:falso');
    const revocar = vi.fn();
    // jsdom no trae createObjectURL: se agrega para la prueba y se quita al terminar.
    Object.assign(URL, { createObjectURL: crear, revokeObjectURL: revocar });
    const enlaces: Array<{ href: string; download: string }> = [];
    const clic = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      enlaces.push({ href: this.href, download: this.download });
    });

    montar('/comprobantes');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'XML B001-00000001' }));
    await waitFor(() => expect(enlaces).toHaveLength(1));
    expect(cabecera).toBe('Bearer token-1');
    expect(crear).toHaveBeenCalledWith(expect.any(Blob));
    expect(enlaces[0]).toEqual({ href: 'blob:falso', download: '20123456789-03-B001-00000001.xml' });
    clic.mockRestore();
    Reflect.deleteProperty(URL, 'createObjectURL');
    Reflect.deleteProperty(URL, 'revokeObjectURL');
  });
});
