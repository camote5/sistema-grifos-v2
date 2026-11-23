import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const CENTRAL = { id: 1, codigo: 'E1', nombre: 'Grifo Central', direccion: 'Av. Principal 123', codigoSunat: '0000', activo: true, bloqueada: false };

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN') {
  const envios: Envio[] = [];
  estacionesVacias();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/estaciones`, () => HttpResponse.json([CENTRAL])),
    http.get(`${BASE}/api/v1/estaciones/1`, () => HttpResponse.json(CENTRAL)),
    http.get(`${BASE}/api/v1/empresa`, () => HttpResponse.json({ ruc: '20100070970', razonSocial: 'Combustibles del Sur SAC', direccionFiscal: 'Av. Fiscal 1' })),
  );
  return envios;
}

function aceptar(envios: Envio[], metodo: 'put' | 'post', ruta: string, respuesta: () => Response) {
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      envios.push({ metodo: metodo.toUpperCase(), ruta, cuerpo: await request.json().catch(() => null) });
      return respuesta();
    }),
  );
}

describe('FormularioEstacion', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('el DUENO no puede registrar ni editar estaciones', async () => {
    preparar('DUENO');
    const enrutador = montar('/estaciones/nueva');
    expect(await screen.findByText('Solo el administrador puede registrar o editar estaciones.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Registrar estación' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Volver a Estaciones' })).toHaveAttribute('href', '/estaciones');
    await enrutador.navigate('/estaciones/1');
    expect(await screen.findByText('Solo el administrador puede registrar o editar estaciones.')).toBeInTheDocument();
  });

  it('crear valida código y anexo antes de enviar, manda los datos y vuelve a la lista con el aviso de las series', async () => {
    const envios = preparar();
    aceptar(envios, 'post', '/estaciones', () => HttpResponse.json({ ...CENTRAL, id: 4, codigo: 'E4', nombre: 'Grifo Sur' }, { status: 201 }));
    const enrutador = montar('/estaciones/nueva');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('Código'), 'E 4!');
    await usuario.type(screen.getByLabelText('Nombre'), 'Grifo Sur');
    await usuario.type(screen.getByLabelText('Dirección'), 'Av. Sur 7');
    await usuario.type(screen.getByLabelText('Código de establecimiento SUNAT'), '12');
    expect(screen.getByLabelText('Cantidad de islas')).toHaveValue('6');
    await usuario.click(screen.getByRole('button', { name: 'Registrar estación' }));
    expect(await screen.findByText('Letras, números y guion; hasta 10.')).toBeInTheDocument();
    expect(screen.getByText('Tiene 4 dígitos.')).toBeInTheDocument();
    expect(envios).toHaveLength(0);

    await usuario.clear(screen.getByLabelText('Código'));
    await usuario.type(screen.getByLabelText('Código'), 'E4');
    await usuario.clear(screen.getByLabelText('Código de establecimiento SUNAT'));
    await usuario.type(screen.getByLabelText('Código de establecimiento SUNAT'), '0003');
    await usuario.click(screen.getByRole('button', { name: 'Registrar estación' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({
      metodo: 'POST',
      ruta: '/estaciones',
      cuerpo: { codigo: 'E4', nombre: 'Grifo Sur', direccion: 'Av. Sur 7', codigoSunat: '0003', cantidadIslas: 6 },
    });
    expect(await screen.findByText('Estación E4 guardada. Ya tiene sus series de boletas, facturas y notas de crédito.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/estaciones');
  });

  it('editar muestra solo nombre, dirección y «Activa», y envía los tres', async () => {
    const envios = preparar();
    aceptar(envios, 'put', '/estaciones/1', () => HttpResponse.json({ ...CENTRAL, nombre: 'Grifo Centro', activo: false }));
    const enrutador = montar('/estaciones/1');
    const usuario = userEvent.setup();
    const nombre = await screen.findByLabelText('Nombre');
    expect(nombre).toHaveValue('Grifo Central');
    expect(screen.getByLabelText('Dirección')).toHaveValue('Av. Principal 123');
    expect(screen.queryByLabelText('Código')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Código de establecimiento SUNAT')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Cantidad de islas')).not.toBeInTheDocument();
    await usuario.clear(nombre);
    await usuario.type(nombre, 'Grifo Centro');
    await usuario.click(screen.getByLabelText('Activa'));
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toEqual([{ metodo: 'PUT', ruta: '/estaciones/1', cuerpo: { nombre: 'Grifo Centro', direccion: 'Av. Principal 123', activo: false } }]));
    expect(await screen.findByText('Estación E1 guardada.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/estaciones');
  });

  it('un 400 de la API marca el campo y un 409 se muestra como mensaje general', async () => {
    const envios = preparar();
    aceptar(envios, 'post', '/estaciones', () =>
      HttpResponse.json({ title: 'Datos inválidos', detail: 'Revisa los campos marcados', errores: { codigoSunat: 'El código de establecimiento SUNAT tiene 4 dígitos' } }, { status: 400 }),
    );
    montar('/estaciones/nueva');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('Código'), 'E4');
    await usuario.type(screen.getByLabelText('Nombre'), 'Grifo Sur');
    await usuario.type(screen.getByLabelText('Dirección'), 'Av. Sur 7');
    await usuario.type(screen.getByLabelText('Código de establecimiento SUNAT'), '0003');
    await usuario.click(screen.getByRole('button', { name: 'Registrar estación' }));
    expect(await screen.findByText('El código de establecimiento SUNAT tiene 4 dígitos')).toBeInTheDocument();

    aceptar(envios, 'post', '/estaciones', () => HttpResponse.json({ title: 'Conflicto', detail: 'Ya existe la estación E4' }, { status: 409 }));
    await usuario.click(screen.getByRole('button', { name: 'Registrar estación' }));
    expect(await screen.findByRole('alert', {}, { timeout: 2000 })).toHaveTextContent('Ya existe la estación E4');
  });

  it('una estación que no existe muestra «No encontramos esa estación»', async () => {
    preparar();
    servidor.use(http.get(`${BASE}/api/v1/estaciones/99`, () => HttpResponse.json({ title: 'No encontrado', detail: 'No existe la estación 99' }, { status: 404 })));
    montar('/estaciones/99');
    expect(await screen.findByText('No encontramos esa estación')).toBeInTheDocument();
  });
});
