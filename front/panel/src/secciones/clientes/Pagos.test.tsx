import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { delay, http, HttpResponse } from 'msw';
import type { JsonBodyType } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, montar } from '../../pruebas/arbol';
import { preparar } from '../../pruebas/credito';
import { fingirPantalla } from '../../pruebas/pantalla';
import { archivoDePrueba, servidor } from '../../pruebas/preparar';

const ADJUNTO = { id: 5, nombre: 'acta firmada.pdf', tipoContenido: 'application/pdf', tamano: 1200, subidoEn: '2026-11-12T10:05:00-05:00' };

const PAGO = {
  id: 9,
  fecha: '2026-11-12T10:00:00-05:00',
  monto: 500,
  medio: 'TRANSFERENCIA',
  referencia: 'OP-123',
  anulado: false,
  adjuntos: [ADJUNTO],
  aplicado: [
    { mes: '2026-11-01', monto: 300 },
    { mes: '2026-10-01', monto: 200 },
  ],
  aplicadoAlMes: 300,
};
const PAGO_ANULADO = {
  id: 10,
  fecha: '2026-11-13T11:00:00-05:00',
  monto: 100,
  medio: 'EFECTIVO',
  anulado: true,
  anuladoMotivo: 'Error de monto',
  adjuntos: [],
  aplicado: [{ mes: '2026-11-01', monto: 100 }],
  aplicadoAlMes: 100,
};

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const MB = 1024 * 1024;

type Peticion = { ruta: string; cuerpo: string; auth: string | null; tipo: string | null };

/** Registra las escrituras (cuerpo como texto, token y tipo de contenido) y responde lo indicado. */
function escrituras(respuestas: Record<string, () => Response>) {
  const vistas: Peticion[] = [];
  servidor.use(
    ...Object.entries(respuestas).map(([ruta, responder]) =>
      http.post(`${BASE}/api/v1${ruta}`, async ({ request }) => {
        vistas.push({ ruta, cuerpo: await request.text(), auth: request.headers.get('Authorization'), tipo: request.headers.get('Content-Type') });
        return responder();
      }),
    ),
  );
  return vistas;
}

const json = (cuerpo: JsonBodyType, estado = 200) => () => HttpResponse.json(cuerpo, { status: estado });
const cuerpoDe = (p: Peticion) => JSON.parse(p.cuerpo) as Record<string, unknown>;

describe('Pagos del mes', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('lista los pagos del mes con lo aplicado a ese mes, el medio, la referencia y los documentos', async () => {
    preparar('ADMIN', { cuenta: { pagos: [PAGO, PAGO_ANULADO] } });
    montar('/clientes/1/credito');
    const tabla = await screen.findByRole('table', { name: 'Pagos del mes' });
    for (const columna of ['Fecha', 'Monto', 'Medio', 'Referencia', 'Documentos']) {
      expect(within(tabla).getByRole('columnheader', { name: columna })).toBeInTheDocument();
    }
    const fila = within(tabla).getByText('12/11/2026 10:00').closest('tr')!;
    // Lo aplicado a este mes es 300; el pago entero fue 500 (lo manda la API, el front no suma ni resta).
    expect(within(fila).getByText('S/ 300.00')).toBeInTheDocument();
    expect(within(fila).getByText('de S/ 500.00')).toBeInTheDocument();
    expect(within(fila).getByText('Transferencia')).toBeInTheDocument();
    expect(within(fila).getByText('OP-123')).toBeInTheDocument();
    expect(within(fila).getByRole('button', { name: 'acta firmada.pdf' })).toBeInTheDocument();
    // Un pago anulado se marca con su motivo y ya no ofrece acciones.
    const anulado = within(tabla).getByText('13/11/2026 11:00').closest('tr')!;
    expect(within(anulado).getByText('Anulado: Error de monto')).toBeInTheDocument();
    expect(within(anulado).queryByRole('button', { name: /^(Anular|Adjuntar)/ })).not.toBeInTheDocument();
  });

  it('sin pagos lo dice', async () => {
    preparar();
    montar('/clientes/1/credito');
    expect(await screen.findByText('Sin pagos aplicados a este mes.')).toBeInTheDocument();
  });

  describe('Registrar pago', () => {
    async function abrir() {
      montar('/clientes/1/credito');
      const usuario = userEvent.setup({ applyAccept: false });
      await screen.findByRole('textbox', { name: 'Monto (S/)' });
      return usuario;
    }

    it('un monto vacio o 0 se avisa y no se envia nada', async () => {
      preparar();
      const vistas = escrituras({ '/clientes/1/pagos': json(PAGO, 201) });
      const usuario = await abrir();
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      expect(await screen.findByText('Escribe el monto con números, por ejemplo 125.50')).toBeInTheDocument();
      await usuario.type(screen.getByRole('textbox', { name: 'Monto (S/)' }), '0');
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      expect(await screen.findByText('El monto debe ser mayor que cero')).toBeInTheDocument();
      expect(vistas).toEqual([]);
    });

    it('un pago mayor que la deuda lo rechaza la API y su mensaje se muestra; el front no descuenta nada', async () => {
      const api = preparar();
      escrituras({ '/clientes/1/pagos': json({ title: 'Unprocessable', detail: 'El pago supera la deuda de S/ 1,250.50' }, 422) });
      const usuario = await abrir();
      await usuario.type(screen.getByRole('textbox', { name: 'Monto (S/)' }), '9999');
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      expect(await screen.findByRole('alert')).toHaveTextContent('El pago supera la deuda de S/ 1,250.50');
      // La deuda sigue siendo la de la API.
      expect(within(screen.getByRole('region', { name: 'Estado de la línea' })).getByText('S/ 1,250.50')).toBeInTheDocument();
      // El rechazo vuelve a pedir lo que pudo cambiar (otro administrador pudo registrar un pago antes).
      await waitFor(() => expect(api.pedidos.lineas).toBeGreaterThan(1));
    });

    it('el pago viaja como JSON con el monto como TEXTO y un uuid; luego se vuelve a pedir la cuenta y la linea', async () => {
      const api = preparar();
      const vistas = escrituras({ '/clientes/1/pagos': json({ ...PAGO, monto: 100.5 }, 201) });
      const usuario = await abrir();
      await usuario.type(screen.getByRole('textbox', { name: 'Monto (S/)' }), '100,50');
      await usuario.selectOptions(screen.getByRole('combobox', { name: 'Medio' }), 'EFECTIVO');
      await usuario.type(screen.getByRole('textbox', { name: 'Referencia' }), 'OP-777');
      await usuario.type(screen.getByRole('textbox', { name: 'Observación' }), 'Pago de octubre');
      const lineasAntes = api.pedidos.lineas;
      const cuentasAntes = api.pedidos.cuentas.length;
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));

      expect(await screen.findByText('Pago de S/ 100.50 registrado.')).toBeInTheDocument();
      expect(vistas).toHaveLength(1);
      expect(vistas[0]!.tipo).toMatch(/application\/json/);
      expect(cuerpoDe(vistas[0]!)).toEqual({
        monto: '100.50',
        medio: 'EFECTIVO',
        referencia: 'OP-777',
        observacion: 'Pago de octubre',
        uuid: expect.stringMatching(UUID),
      });
      await waitFor(() => expect(api.pedidos.lineas).toBeGreaterThan(lineasAntes));
      await waitFor(() => expect(api.pedidos.cuentas.length).toBeGreaterThan(cuentasAntes));
      expect(screen.getByRole('textbox', { name: 'Monto (S/)' })).toHaveValue('');
    });

    it('si el envio falla y se repite, el uuid es el mismo (un doble clic no registra dos pagos); tras un pago nuevo cambia', async () => {
      preparar();
      let intentos = 0;
      const vistas = escrituras({
        '/clientes/1/pagos': () => (++intentos === 1 ? HttpResponse.json({ title: 'Error', detail: 'Sin conexión con la base' }, { status: 500 }) : HttpResponse.json(PAGO, { status: 201 })),
      });
      const usuario = await abrir();
      await usuario.type(screen.getByRole('textbox', { name: 'Monto (S/)' }), '50');
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      expect(await screen.findByRole('alert')).toHaveTextContent('Sin conexión con la base');
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      await screen.findByText(/registrado\.$/);
      expect(vistas).toHaveLength(2);
      expect(cuerpoDe(vistas[1]!).uuid).toBe(cuerpoDe(vistas[0]!).uuid);

      await usuario.type(screen.getByRole('textbox', { name: 'Monto (S/)' }), '20');
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      await waitFor(() => expect(vistas).toHaveLength(3));
      expect(cuerpoDe(vistas[2]!).uuid).not.toBe(cuerpoDe(vistas[0]!).uuid);
    });

    it.each([
      ['de 6 MB', archivoDePrueba('grande.pdf', 'x', 'application/pdf', 6 * MB), 'pesa más de 5 MB'],
      ['.docx', archivoDePrueba('acuerdo.docx', 'x', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'), 'no es PDF, JPG ni PNG'],
    ])('un adjunto %s se avisa antes de subir: ni el pago ni el archivo se envian', async (_, archivo, mensaje) => {
      preparar();
      const vistas = escrituras({ '/clientes/1/pagos': json(PAGO, 201), '/clientes/1/pagos/9/documentos': json(ADJUNTO, 201) });
      const usuario = await abrir();
      await usuario.type(screen.getByRole('textbox', { name: 'Monto (S/)' }), '50');
      await usuario.upload(screen.getByLabelText('Documentos firmados (opcional)'), archivo);
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      expect(await screen.findByText(new RegExp(mensaje))).toBeInTheDocument();
      expect(vistas).toEqual([]);
    });

    it('con un PDF valido registra el pago y luego sube el archivo al pago nuevo (multipart con el token)', async () => {
      preparar();
      const vistas = escrituras({ '/clientes/1/pagos': json(PAGO, 201), '/clientes/1/pagos/9/documentos': json(ADJUNTO, 201) });
      const usuario = await abrir();
      await usuario.type(screen.getByRole('textbox', { name: 'Monto (S/)' }), '50');
      await usuario.upload(screen.getByLabelText('Documentos firmados (opcional)'), archivoDePrueba('acta.pdf', 'contenido-del-acta'));
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      await waitFor(() => expect(vistas).toHaveLength(2));
      expect(vistas.map((v) => v.ruta)).toEqual(['/clientes/1/pagos', '/clientes/1/pagos/9/documentos']);
      expect(vistas[1]!.tipo).toMatch(/^multipart\/form-data; boundary=/);
      expect(vistas[1]!.auth).toBe('Bearer token-1');
      expect(vistas[1]!.cuerpo).toContain('name="archivo"; filename="acta.pdf"');
      expect(vistas[1]!.cuerpo).toContain('contenido-del-acta');
      expect(await screen.findByText(/Pago de S\/ 500\.00 registrado\./)).toBeInTheDocument();
    });

    it('si el pago quedo y un adjunto falla, lo dice y no vuelve a registrar el pago', async () => {
      preparar();
      const vistas = escrituras({
        '/clientes/1/pagos': json(PAGO, 201),
        '/clientes/1/pagos/9/documentos': json({ title: 'Unprocessable', detail: 'Solo se adjuntan PDF, JPG o PNG de hasta 5 MB' }, 422),
      });
      const usuario = await abrir();
      await usuario.type(screen.getByRole('textbox', { name: 'Monto (S/)' }), '50');
      await usuario.upload(screen.getByLabelText('Documentos firmados (opcional)'), archivoDePrueba('acta.pdf', 'no es un pdf'));
      await usuario.click(screen.getByRole('button', { name: 'Registrar pago' }));
      expect(await screen.findByRole('alert')).toHaveTextContent('acta.pdf no se adjuntó: Solo se adjuntan PDF, JPG o PNG de hasta 5 MB. Puedes adjuntarlo después.');
      expect(screen.getByText(/Pago de S\/ 500\.00 registrado\./)).toBeInTheDocument();
      expect(vistas.filter((v) => v.ruta === '/clientes/1/pagos')).toHaveLength(1);
    });
  });

  describe('Adjuntar a un pago', () => {
    it('«Adjuntar» abre el cuadro, valida antes de subir y sube el archivo al pago de esa fila', async () => {
      const api = preparar('ADMIN', { cuenta: { pagos: [PAGO] } });
      const vistas = escrituras({ '/clientes/1/pagos/9/documentos': json(ADJUNTO, 201) });
      montar('/clientes/1/credito');
      const usuario = userEvent.setup({ applyAccept: false });
      await usuario.click(await screen.findByRole('button', { name: /^Adjuntar documentos al pago del 12\/11\/2026/ }));
      const dialogo = screen.getByRole('dialog', { name: 'Adjuntar documentos' });

      await usuario.upload(within(dialogo).getByLabelText('Archivos'), archivoDePrueba('grande.png', 'x', 'image/png', 6 * MB));
      await usuario.click(within(dialogo).getByRole('button', { name: 'Subir' }));
      expect(await within(dialogo).findByText(/pesa más de 5 MB/)).toBeInTheDocument();
      expect(vistas).toEqual([]);

      const cuentasAntes = api.pedidos.cuentas.length;
      await usuario.upload(within(dialogo).getByLabelText('Archivos'), archivoDePrueba('firma.png', 'imagen', 'image/png'));
      await usuario.click(within(dialogo).getByRole('button', { name: 'Subir' }));
      expect(await screen.findByText('Documento adjuntado.')).toBeInTheDocument();
      expect(vistas).toHaveLength(1);
      expect(vistas[0]!.cuerpo).toContain('filename="firma.png"');
      await waitFor(() => expect(api.pedidos.cuentas.length).toBeGreaterThan(cuentasAntes));
      expect(screen.queryByRole('dialog', { name: 'Adjuntar documentos' })).not.toBeInTheDocument();
    });
  });

  describe('Anular pago', () => {
    async function abrirAnulacion() {
      const api = preparar('ADMIN', { cuenta: { pagos: [PAGO] } });
      montar('/clientes/1/credito');
      const usuario = userEvent.setup();
      await usuario.click(await screen.findByRole('button', { name: /^Anular pago del 12\/11\/2026/ }));
      return { api, usuario, dialogo: screen.getByRole('dialog', { name: 'Anular pago' }) };
    }

    it('pide confirmacion con motivo: sin motivo no se envia; Cancelar no hace nada', async () => {
      const vistas = escrituras({ '/clientes/1/pagos/9/anular': json({ ...PAGO, anulado: true }) });
      const { usuario, dialogo } = await abrirAnulacion();
      expect(within(dialogo).getByText(/La deuda volverá a subir/)).toBeInTheDocument();
      await usuario.click(within(dialogo).getByRole('button', { name: 'Anular pago' }));
      expect(await within(dialogo).findByText('Indica el motivo.')).toBeInTheDocument();
      await usuario.click(within(dialogo).getByRole('button', { name: 'Cancelar' }));
      expect(vistas).toEqual([]);
    });

    it('con motivo envia la anulacion, avisa y vuelve a pedir la cuenta y la linea', async () => {
      const { api, usuario, dialogo } = await abrirAnulacion();
      const vistas = escrituras({ '/clientes/1/pagos/9/anular': json({ ...PAGO, anulado: true }) });
      await usuario.type(within(dialogo).getByRole('textbox', { name: 'Motivo (obligatorio)' }), '  Depósito duplicado ');
      const lineasAntes = api.pedidos.lineas;
      const cuentasAntes = api.pedidos.cuentas.length;
      await usuario.click(within(dialogo).getByRole('button', { name: 'Anular pago' }));
      expect(await screen.findByText('Pago anulado: la deuda volvió a subir.')).toBeInTheDocument();
      expect(vistas).toHaveLength(1);
      expect(cuerpoDe(vistas[0]!)).toEqual({ motivo: 'Depósito duplicado' });
      await waitFor(() => expect(api.pedidos.cuentas.length).toBeGreaterThan(cuentasAntes));
      await waitFor(() => expect(api.pedidos.lineas).toBeGreaterThan(lineasAntes));
    });

    it('mientras la anulacion esta en curso, los botones «Anular» de las filas quedan deshabilitados', async () => {
      const { usuario, dialogo } = await abrirAnulacion();
      servidor.use(
        http.post(`${BASE}/api/v1/clientes/1/pagos/9/anular`, async () => {
          await delay(200);
          return HttpResponse.json({ ...PAGO, anulado: true });
        }),
      );
      await usuario.type(within(dialogo).getByRole('textbox', { name: 'Motivo (obligatorio)' }), 'Duplicado');
      await usuario.click(within(dialogo).getByRole('button', { name: 'Anular pago' }));
      expect(await screen.findByRole('button', { name: /^Anular pago del 12\/11\/2026/ })).toBeDisabled();
      expect(await screen.findByText('Pago anulado: la deuda volvió a subir.')).toBeInTheDocument();
    });

    it('un pago ya anulado o de un periodo cerrado: se muestra el mensaje de la API y la tabla se vuelve a pedir', async () => {
      const { api, usuario, dialogo } = await abrirAnulacion();
      escrituras({ '/clientes/1/pagos/9/anular': json({ title: 'Conflict', detail: 'El pago ya está anulado' }, 409) });
      await usuario.type(within(dialogo).getByRole('textbox', { name: 'Motivo (obligatorio)' }), 'Duplicado');
      const cuentasAntes = api.pedidos.cuentas.length;
      await usuario.click(within(dialogo).getByRole('button', { name: 'Anular pago' }));
      expect(await screen.findByRole('alert')).toHaveTextContent('El pago ya está anulado');
      await waitFor(() => expect(api.pedidos.cuentas.length).toBeGreaterThan(cuentasAntes));
    });
  });

  it('el dueño ve los pagos, descarga documentos y comprobantes, pero no registra, adjunta ni anula', async () => {
    preparar('DUENO', { cuenta: { pagos: [PAGO] } });
    montar('/clientes/1/credito');
    const tabla = await screen.findByRole('table', { name: 'Pagos del mes' });
    expect(within(tabla).getByRole('button', { name: 'acta firmada.pdf' })).toBeInTheDocument();
    expect(within(tabla).queryByRole('columnheader', { name: 'Acciones' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Anular/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Adjuntar/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Registrar pago' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Descargar zip' })).toBeInTheDocument();
  });
});
