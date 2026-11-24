import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, montar } from '../../pruebas/arbol';
import { preparar } from '../../pruebas/credito';
import { fingirPantalla } from '../../pruebas/pantalla';
import { archivoDePrueba, servidor } from '../../pruebas/preparar';

const ADJUNTO = { id: 5, nombre: 'acta firmada.pdf', tipoContenido: 'application/pdf', tamano: 1200, subidoEn: '2026-11-12T10:05:00-05:00' };
const PAGO = { id: 9, fecha: '2026-11-12T10:00:00-05:00', monto: 500, medio: 'TRANSFERENCIA', anulado: false, adjuntos: [ADJUNTO], aplicadoAlMes: 500 };

const PENDIENTE = { id: 3, ventaId: 12, comprobante: 'F001-124', monto: 80.25, estado: 'PENDIENTE', creadaEn: '2026-11-11T10:00:00-05:00', adjuntos: [] };
const REGISTRADA = {
  id: 4,
  ventaId: 13,
  comprobante: 'F001-130',
  monto: 20,
  estado: 'REGISTRADA',
  medio: 'TRANSFERENCIA',
  referencia: 'DEV-1',
  devueltaEn: '2026-11-14T10:00:00-05:00',
  adjuntos: [{ id: 8, nombre: 'devolucion.png', tipoContenido: 'image/png', tamano: 10, subidoEn: '2026-11-14T10:05:00-05:00' }],
};
const CANCELADA = { id: 5, ventaId: 14, comprobante: 'F001-131', monto: 10, estado: 'CANCELADA', creadaEn: '2026-11-12T10:00:00-05:00', adjuntos: [] };

type Peticion = { cuerpo: string; auth: string | null };
function escribir(ruta: string, respuesta: () => Response) {
  const vistas: Peticion[] = [];
  servidor.use(
    http.post(`${BASE}/api/v1${ruta}`, async ({ request }) => {
      vistas.push({ cuerpo: await request.text(), auth: request.headers.get('Authorization') });
      return respuesta();
    }),
  );
  return vistas;
}

let restaurarEspia: (() => void) | undefined;

/** `guardar` crea un enlace temporal: se intercepta el clic para ver el nombre con que se descarga. */
function espiarDescargas() {
  const descargas: Array<{ href: string; nombre: string }> = [];
  const blobs: Blob[] = [];
  Object.assign(URL, { createObjectURL: (blob: Blob) => (blobs.push(blob), 'blob:falso'), revokeObjectURL: vi.fn() });
  const clic = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
    descargas.push({ href: this.href, nombre: this.download });
  });
  // Se restaura en `afterEach`: una aserción fallida no deja el espía puesto para las pruebas siguientes.
  restaurarEspia = () => {
    clic.mockRestore();
    Reflect.deleteProperty(URL, 'createObjectURL');
    Reflect.deleteProperty(URL, 'revokeObjectURL');
  };
  return { descargas, blobs };
}

describe('Documentos, devoluciones y descargas', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => {
    vi.unstubAllGlobals();
    restaurarEspia?.();
    restaurarEspia = undefined;
  });

  it('un documento firmado se descarga con la sesion y el nombre que manda la API (también UTF-8)', async () => {
    preparar('DUENO', { cuenta: { pagos: [PAGO] } });
    let auth: string | null = null;
    servidor.use(
      http.get(`${BASE}/api/v1/clientes/1/documentos/5`, ({ request }) => {
        auth = request.headers.get('Authorization');
        return new HttpResponse('%PDF-', {
          headers: { 'Content-Type': 'application/pdf', 'Content-Disposition': "attachment; filename*=UTF-8''Acta%20%E2%80%93%20firmada.pdf" },
        });
      }),
    );
    const espia = espiarDescargas();
    montar('/clientes/1/credito');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'acta firmada.pdf' }));
    await waitFor(() => expect(espia.descargas).toHaveLength(1));
    expect(auth).toBe('Bearer token-1');
    expect(espia.descargas[0]).toEqual({ href: 'blob:falso', nombre: 'Acta – firmada.pdf' });
  });

  it('si la descarga de un documento falla, se muestra el mensaje de la API y no se baja nada', async () => {
    preparar('ADMIN', { cuenta: { pagos: [PAGO] } });
    servidor.use(
      http.get(`${BASE}/api/v1/clientes/1/documentos/5`, () => HttpResponse.json({ title: 'Not Found', detail: 'El documento no existe' }, { status: 404 })),
    );
    const espia = espiarDescargas();
    montar('/clientes/1/credito');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'acta firmada.pdf' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('El documento no existe');
    expect(espia.descargas).toEqual([]);
  });

  describe('Devoluciones', () => {
    it('lista cada devolucion con su estado en palabras; solo las pendientes ofrecen «Registrar devolución»', async () => {
      preparar('ADMIN', { cuenta: { devoluciones: [PENDIENTE, REGISTRADA, CANCELADA] } });
      montar('/clientes/1/credito');
      const tabla = await screen.findByRole('table', { name: 'Devoluciones' });
      for (const columna of ['Comprobante anulado', 'Monto', 'Estado', 'Documentos']) {
        expect(within(tabla).getByRole('columnheader', { name: columna })).toBeInTheDocument();
      }
      const pendiente = within(tabla).getByText('F001-124').closest('tr')!;
      expect(within(pendiente).getByText('S/ 80.25')).toBeInTheDocument();
      expect(within(pendiente).getByText('Por devolver')).toBeInTheDocument();
      expect(within(pendiente).getByRole('button', { name: 'Registrar devolución de F001-124' })).toBeInTheDocument();
      const registrada = within(tabla).getByText('F001-130').closest('tr')!;
      expect(within(registrada).getByText('Devuelta')).toBeInTheDocument();
      expect(within(registrada).getByText(/Transferencia DEV-1/)).toBeInTheDocument();
      expect(within(registrada).getByRole('button', { name: 'devolucion.png' })).toBeInTheDocument();
      expect(within(registrada).queryByRole('button', { name: /^Registrar devolución/ })).not.toBeInTheDocument();
      expect(within(tabla).getByText('Cancelada: se anuló el pago')).toBeInTheDocument();
    });

    it('sin devoluciones no se muestra la tabla', async () => {
      preparar();
      montar('/clientes/1/credito');
      await screen.findByRole('table', { name: 'Cargos a crédito del mes' });
      expect(screen.queryByRole('table', { name: 'Devoluciones' })).not.toBeInTheDocument();
    });

    it('«Registrar devolución» envia medio y referencia y vuelve a pedir la cuenta', async () => {
      const api = preparar('ADMIN', { cuenta: { devoluciones: [PENDIENTE] } });
      const vistas = escribir('/clientes/1/devoluciones/3/registrar', () => HttpResponse.json({ ...PENDIENTE, estado: 'REGISTRADA' }));
      montar('/clientes/1/credito');
      const usuario = userEvent.setup();
      await usuario.click(await screen.findByRole('button', { name: 'Registrar devolución de F001-124' }));
      const dialogo = screen.getByRole('dialog', { name: 'Registrar devolución' });
      await usuario.selectOptions(within(dialogo).getByRole('combobox', { name: 'Medio' }), 'DEPOSITO');
      await usuario.type(within(dialogo).getByRole('textbox', { name: 'Referencia' }), 'OP-9');
      const antes = api.pedidos.cuentas.length;
      await usuario.click(within(dialogo).getByRole('button', { name: 'Registrar devolución' }));
      expect(await screen.findByText('Devolución registrada.')).toBeInTheDocument();
      expect(JSON.parse(vistas[0]!.cuerpo)).toEqual({ medio: 'DEPOSITO', referencia: 'OP-9' });
      await waitFor(() => expect(api.pedidos.cuentas.length).toBeGreaterThan(antes));
    });

    it('el rechazo de la API se muestra en el cuadro y no se cierra', async () => {
      preparar('ADMIN', { cuenta: { devoluciones: [PENDIENTE] } });
      escribir('/clientes/1/devoluciones/3/registrar', () => HttpResponse.json({ title: 'Conflict', detail: 'La devolución ya fue registrada' }, { status: 409 }));
      montar('/clientes/1/credito');
      const usuario = userEvent.setup();
      await usuario.click(await screen.findByRole('button', { name: 'Registrar devolución de F001-124' }));
      const dialogo = screen.getByRole('dialog', { name: 'Registrar devolución' });
      await usuario.click(within(dialogo).getByRole('button', { name: 'Registrar devolución' }));
      expect(await within(dialogo).findByRole('alert')).toHaveTextContent('La devolución ya fue registrada');
    });

    it('«Adjuntar» a una devolucion sube a su ruta, con la misma validacion de tipo y tamaño', async () => {
      preparar('ADMIN', { cuenta: { devoluciones: [REGISTRADA] } });
      const vistas = escribir('/clientes/1/devoluciones/4/documentos', () => HttpResponse.json(REGISTRADA.adjuntos[0], { status: 201 }));
      montar('/clientes/1/credito');
      const usuario = userEvent.setup({ applyAccept: false });
      await usuario.click(await screen.findByRole('button', { name: 'Adjuntar documentos a la devolución de F001-130' }));
      const dialogo = screen.getByRole('dialog', { name: 'Adjuntar documentos' });
      await usuario.upload(within(dialogo).getByLabelText('Archivos'), archivoDePrueba('nota.docx', 'x', 'application/msword'));
      await usuario.click(within(dialogo).getByRole('button', { name: 'Subir' }));
      expect(await within(dialogo).findByText(/no es PDF, JPG ni PNG/)).toBeInTheDocument();
      expect(vistas).toEqual([]);
      await usuario.upload(within(dialogo).getByLabelText('Archivos'), archivoDePrueba('recibo.pdf', 'recibo'));
      await usuario.click(within(dialogo).getByRole('button', { name: 'Subir' }));
      expect(await screen.findByText('Documento adjuntado.')).toBeInTheDocument();
      expect(vistas[0]!.cuerpo).toContain('filename="recibo.pdf"');
      expect(vistas[0]!.auth).toBe('Bearer token-1');
    });

    it('el dueño ve las devoluciones y sus documentos, sin acciones', async () => {
      preparar('DUENO', { cuenta: { devoluciones: [PENDIENTE, REGISTRADA] } });
      montar('/clientes/1/credito');
      const tabla = await screen.findByRole('table', { name: 'Devoluciones' });
      expect(within(tabla).getByRole('button', { name: 'devolucion.png' })).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /^Registrar devolución/ })).not.toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /^Adjuntar/ })).not.toBeInTheDocument();
    });
  });

  describe('Descargar comprobantes (zip)', () => {
    it('baja el zip con la sesion y el nombre de la API; el rango «Semana» va de lunes a domingo', async () => {
      preparar('ADMIN');
      const pedidos: Array<{ desde: string | null; hasta: string | null; auth: string | null }> = [];
      servidor.use(
        http.get(`${BASE}/api/v1/clientes/1/comprobantes/descarga`, ({ request }) => {
          const p = new URL(request.url).searchParams;
          pedidos.push({ desde: p.get('desde'), hasta: p.get('hasta'), auth: request.headers.get('Authorization') });
          return new HttpResponse('PK', {
            headers: { 'Content-Type': 'application/zip', 'Content-Disposition': 'attachment; filename="20100000001-2026-11-16-2026-11-22.zip"' },
          });
        }),
      );
      const espia = espiarDescargas();
      montar('/clientes/1/credito');
      const usuario = userEvent.setup();
      await usuario.selectOptions(await screen.findByRole('combobox', { name: 'Rango' }), 'semana');
      await usuario.clear(screen.getByLabelText('Fecha'));
      await usuario.type(screen.getByLabelText('Fecha'), '2026-11-18');
      await usuario.click(screen.getByRole('button', { name: 'Descargar zip' }));
      await waitFor(() => expect(espia.descargas).toHaveLength(1));
      expect(pedidos).toEqual([{ desde: '2026-11-16', hasta: '2026-11-22', auth: 'Bearer token-1' }]);
      expect(espia.descargas[0]!.nombre).toBe('20100000001-2026-11-16-2026-11-22.zip');
      expect(await espia.blobs[0]!.text()).toBe('PK');

      await usuario.selectOptions(screen.getByRole('combobox', { name: 'Rango' }), 'mes');
      await usuario.click(screen.getByRole('button', { name: 'Descargar zip' }));
      await waitFor(() => expect(pedidos).toHaveLength(2));
      expect(pedidos[1]).toMatchObject({ desde: '2026-11-01', hasta: '2026-11-30' });
    });

    it('si la API no tiene comprobantes en el rango, muestra su mensaje y no descarga', async () => {
      preparar('DUENO');
      servidor.use(
        http.get(`${BASE}/api/v1/clientes/1/comprobantes/descarga`, () =>
          HttpResponse.json({ title: 'Not Found', detail: 'No hay comprobantes en ese rango' }, { status: 404 }),
        ),
      );
      const espia = espiarDescargas();
      montar('/clientes/1/credito');
      await userEvent.setup().click(await screen.findByRole('button', { name: 'Descargar zip' }));
      expect(await screen.findByRole('alert')).toHaveTextContent('No hay comprobantes en ese rango');
      expect(espia.descargas).toEqual([]);
    });
  });
});
