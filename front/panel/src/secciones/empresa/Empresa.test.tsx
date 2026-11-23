import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const EMPRESA = { ruc: '20100070970', razonSocial: 'Combustibles del Sur SAC', nombreComercial: 'Grifo Sur', direccionFiscal: 'Av. Fiscal 1', ubigeo: '150101' };

type Envio = { cuerpo: unknown };

function preparar(rol = 'ADMIN', empresa: unknown = EMPRESA) {
  const envios: Envio[] = [];
  const pedidos = { empresa: 0 };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/empresa`, () => {
      pedidos.empresa += 1;
      return empresa === null
        ? HttpResponse.json({ title: 'No encontrado', detail: 'Aún no se registraron los datos de la empresa' }, { status: 404 })
        : HttpResponse.json(empresa);
    }),
  );
  return { envios, pedidos };
}

function aceptarPut(envios: Envio[], respuesta: () => Response) {
  servidor.use(
    http.put(`${BASE}/api/v1/empresa`, async ({ request }) => {
      envios.push({ cuerpo: await request.json() });
      return respuesta();
    }),
  );
}

describe('Empresa', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('el DUENO no ve los datos de la empresa para cambiarlos', async () => {
    const { pedidos } = preparar('DUENO');
    montar('/empresa');
    expect(await screen.findByText('Solo el administrador puede cambiar los datos de la empresa emisora.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Guardar' })).not.toBeInTheDocument();
    expect(pedidos.empresa).toBe(0);
  });

  it('muestra los datos actuales, y guarda solo lo escrito: los opcionales vacíos no se envían', async () => {
    const { envios } = preparar();
    aceptarPut(envios, () => HttpResponse.json(EMPRESA));
    const enrutador = montar('/empresa');
    const usuario = userEvent.setup();
    expect(await screen.findByLabelText('RUC')).toHaveValue('20100070970');
    expect(screen.getByLabelText('Razón social')).toHaveValue('Combustibles del Sur SAC');
    expect(screen.getByLabelText('Nombre comercial')).toHaveValue('Grifo Sur');
    expect(screen.getByLabelText('Dirección fiscal')).toHaveValue('Av. Fiscal 1');
    expect(screen.getByLabelText('Ubigeo')).toHaveValue('150101');
    expect(screen.getByText('Estos datos salen en cada comprobante. Sin ellos no se puede enviar nada a SUNAT.')).toBeInTheDocument();

    await usuario.clear(screen.getByLabelText('Nombre comercial'));
    await usuario.clear(screen.getByLabelText('Ubigeo'));
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toEqual([{ cuerpo: { ruc: '20100070970', razonSocial: 'Combustibles del Sur SAC', direccionFiscal: 'Av. Fiscal 1' } }]));
    expect(await screen.findByText('Datos de la empresa guardados.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/estaciones');
  });

  it('un RUC de 10 dígitos se marca en el campo y no se envía', async () => {
    const { envios } = preparar();
    aceptarPut(envios, () => HttpResponse.json(EMPRESA));
    montar('/empresa');
    const usuario = userEvent.setup();
    const ruc = await screen.findByLabelText('RUC');
    await usuario.clear(ruc);
    await usuario.type(ruc, '2010007097');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    expect(await screen.findByText('El RUC tiene 11 dígitos.')).toBeInTheDocument();
    expect(envios).toHaveLength(0);
  });

  it('el 422 de la API por un RUC que no es válido se muestra y no se pierde lo escrito', async () => {
    const { envios } = preparar();
    aceptarPut(envios, () => HttpResponse.json({ title: 'Regla de negocio', detail: 'El RUC 20100070971 no es válido' }, { status: 422 }));
    montar('/empresa');
    const usuario = userEvent.setup();
    const ruc = await screen.findByLabelText('RUC');
    await usuario.clear(ruc);
    await usuario.type(ruc, '20100070971');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('El RUC 20100070971 no es válido');
    expect(screen.getByLabelText('RUC')).toHaveValue('20100070971');
    expect(envios).toHaveLength(1);
  });

  it('el 400 de la API marca el campo que dice', async () => {
    const { envios } = preparar();
    aceptarPut(envios, () =>
      HttpResponse.json({ title: 'Datos inválidos', detail: 'Revisa los campos marcados', errores: { ubigeo: 'El ubigeo tiene 6 dígitos' } }, { status: 400 }),
    );
    montar('/empresa');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Guardar' }));
    expect(await screen.findByText('El ubigeo tiene 6 dígitos')).toBeInTheDocument();
  });

  it('sin datos registrados (404) el formulario empieza vacío', async () => {
    const { envios } = preparar('ADMIN', null);
    aceptarPut(envios, () => HttpResponse.json(EMPRESA));
    montar('/empresa');
    const usuario = userEvent.setup();
    expect(await screen.findByLabelText('RUC')).toHaveValue('');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    expect(await screen.findByText('El RUC tiene 11 dígitos.')).toBeInTheDocument();
    expect(screen.getByText('Escribe la razón social.')).toBeInTheDocument();
    expect(screen.getByText('Escribe la dirección fiscal.')).toBeInTheDocument();
    expect(envios).toHaveLength(0);
  });
});
