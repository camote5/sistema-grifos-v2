import { QueryClient } from '@tanstack/react-query';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, FuenteFalsa, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const CENTRAL = {
  id: 1,
  codigo: 'E1',
  nombre: 'Grifo Central',
  direccion: 'Av. Principal 123',
  codigoSunat: '0000',
  activo: true,
  bloqueada: false,
};
const NORTE = {
  id: 2,
  codigo: 'E2',
  nombre: 'Grifo Norte',
  direccion: 'Jr. Norte 45',
  codigoSunat: '0001',
  activo: true,
  bloqueada: true,
  bloqueoMotivo: 'Fuga en el tanque 2',
  bloqueadaEn: '2026-11-23T15:00:00Z',
};
const INACTIVA = { id: 3, codigo: 'E3', nombre: 'Grifo Viejo', direccion: 'Calle 9', codigoSunat: '0002', activo: false, bloqueada: false };
const EMPRESA = { ruc: '20100070970', razonSocial: 'Combustibles del Sur SAC', direccionFiscal: 'Av. Fiscal 1' };

type Envio = { ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN', empresa: unknown = EMPRESA, enVivo = false) {
  const estado = {
    estaciones: [{ ...CENTRAL }, { ...NORTE }, { ...INACTIVA }] as Array<Record<string, unknown>>,
    pedidos: [] as URLSearchParams[],
    monitoreo: 0,
    envios: [] as Envio[],
  };
  estacionesVacias();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () =>
      enVivo ? HttpResponse.json({ ticket: 't' }) : new HttpResponse(null, { status: 503 }),
    ),
    http.get(`${BASE}/api/v1/estaciones`, ({ request }) => {
      const parametros = new URL(request.url).searchParams;
      estado.pedidos.push(parametros);
      return HttpResponse.json(parametros.get('soloActivas') === 'true' ? estado.estaciones.filter((e) => e.activo) : estado.estaciones);
    }),
    http.get(`${BASE}/api/v1/empresa`, () =>
      empresa === null
        ? HttpResponse.json({ title: 'No encontrado', detail: 'Aún no se registraron los datos de la empresa' }, { status: 404 })
        : HttpResponse.json(empresa),
    ),
    http.get(`${BASE}/api/v1/monitoreo/estaciones`, () => {
      estado.monitoreo += 1;
      return HttpResponse.json(
        estado.estaciones
          .filter((e) => e.activo)
          .map((e) => ({ estacionId: e.id, codigo: e.codigo, nombre: e.nombre, bloqueada: e.bloqueada, bloqueoMotivo: e.bloqueoMotivo ?? null })),
      );
    }),
  );
  return estado;
}

/** El bloqueo cambia la estación en el «servidor» y la devuelve. */
function aceptarBloqueo(estado: ReturnType<typeof preparar>, id: number) {
  servidor.use(
    http.post(`${BASE}/api/v1/estaciones/${id}/bloqueo`, async ({ request }) => {
      const cuerpo = (await request.json()) as { bloquear: boolean; motivo?: string };
      estado.envios.push({ ruta: `/estaciones/${id}/bloqueo`, cuerpo });
      const e = estado.estaciones.find((x) => x.id === id)!;
      e.bloqueada = cuerpo.bloquear;
      e.bloqueoMotivo = cuerpo.bloquear ? cuerpo.motivo : null;
      return HttpResponse.json(e);
    }),
  );
}

const tarjeta = (nombre: string) => screen.getByRole('article', { name: nombre });

describe('Estaciones', () => {
  beforeEach(() => {
    fingirPantalla(true);
    FuenteFalsa.todas = [];
  });
  afterEach(() => {
    vi.restoreAllMocks();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('lista todas las estaciones con su estado y el emisor, y ofrece «Nueva estación», «Editar» y «Empresa emisora» al administrador', async () => {
    const api = preparar();
    montar('/estaciones');
    expect(await screen.findByRole('heading', { level: 1, name: 'Estaciones' })).toBeInTheDocument();
    const central = await screen.findByRole('article', { name: 'Grifo Central' });
    expect(central).toHaveTextContent('E1');
    expect(central).toHaveTextContent('Av. Principal 123 · anexo SUNAT 0000');
    expect(within(central).getByText('En operación')).toBeInTheDocument();
    expect(within(tarjeta('Grifo Norte')).getByText('Bloqueada')).toBeInTheDocument();
    expect(tarjeta('Grifo Norte')).toHaveTextContent('Fuga en el tanque 2');
    expect(within(tarjeta('Grifo Viejo')).getByText('Inactiva')).toBeInTheDocument();
    expect(screen.getByText('Combustibles del Sur SAC').closest('p')).toHaveTextContent('Emisor: Combustibles del Sur SAC · RUC 20100070970');

    expect(screen.getByRole('link', { name: 'Nueva estación' })).toHaveAttribute('href', '/estaciones/nueva');
    expect(screen.getByRole('link', { name: 'Empresa emisora' })).toHaveAttribute('href', '/empresa');
    expect(within(central).getByRole('link', { name: 'Editar Grifo Central' })).toHaveAttribute('href', '/estaciones/1');
    // el bloqueo de emergencia es del dueño: al administrador no se le ofrece
    expect(screen.queryByRole('button', { name: /Bloqueo de emergencia/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Desbloquear/ })).not.toBeInTheDocument();
    // La lista completa pide también las inactivas.
    expect(api.pedidos.some((p) => !p.has('soloActivas'))).toBe(true);
    expect(screen.getByRole('link', { name: 'Estaciones' })).toHaveAttribute('aria-current', 'page');
  });

  it('sin datos de la empresa avisa que no se puede enviar a SUNAT y enlaza a registrarlos', async () => {
    preparar('ADMIN', null);
    montar('/estaciones');
    expect(await screen.findByText(/Faltan los datos de la empresa emisora/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Registrarlos' })).toHaveAttribute('href', '/empresa');
  });

  it('el DUENO bloquea y desbloquea pero no ve «Nueva estación», «Editar» ni «Empresa emisora»', async () => {
    const api = preparar('DUENO');
    aceptarBloqueo(api, 1);
    aceptarBloqueo(api, 2);
    montar('/estaciones');
    await screen.findByRole('article', { name: 'Grifo Central' });
    expect(screen.queryByRole('link', { name: 'Nueva estación' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Empresa emisora' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /^Editar/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Registrarlos' })).not.toBeInTheDocument();
    expect(within(tarjeta('Grifo Central')).getByRole('button', { name: 'Bloqueo de emergencia de Grifo Central' })).toBeInTheDocument();
    expect(within(tarjeta('Grifo Norte')).getByRole('button', { name: 'Desbloquear Grifo Norte' })).toBeInTheDocument();
    // El Marco no le ofrece Solicitudes ni Empresa.
    expect(screen.queryByRole('link', { name: /Solicitudes de ingreso/ })).not.toBeInTheDocument();

    const usuario = userEvent.setup();
    await usuario.click(within(tarjeta('Grifo Central')).getByRole('button', { name: 'Bloqueo de emergencia de Grifo Central' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Bloqueo de emergencia' });
    await usuario.type(within(dialogo).getByLabelText('Motivo'), 'Corte de luz');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Bloquear estación' }));
    await waitFor(() => expect(api.envios).toEqual([{ ruta: '/estaciones/1/bloqueo', cuerpo: { bloquear: true, motivo: 'Corte de luz' } }]));
  });

  it('bloquear sin motivo muestra un mensaje y no envía nada; con motivo bloquea, avisa y vuelve a pedir estaciones y monitoreo', async () => {
    const api = preparar('DUENO');
    aceptarBloqueo(api, 1);
    const invalidar = vi.spyOn(QueryClient.prototype, 'invalidateQueries');
    montar('/estaciones');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Bloqueo de emergencia de Grifo Central' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Bloqueo de emergencia' });
    expect(dialogo).toHaveTextContent('Mientras dure, la estación no vende ni abre cajas.');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Bloquear estación' }));
    expect(await within(dialogo).findByText('Escribe el motivo del bloqueo.')).toBeInTheDocument();
    expect(api.envios).toHaveLength(0);

    await usuario.type(within(dialogo).getByLabelText('Motivo'), '  Inspección  ');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Bloquear estación' }));
    await waitFor(() => expect(api.envios).toEqual([{ ruta: '/estaciones/1/bloqueo', cuerpo: { bloquear: true, motivo: 'Inspección' } }]));
    const aviso = await screen.findByText('Grifo Central: bloqueada, no se puede vender.');
    expect(aviso.closest('[role="status"]')).not.toBeNull();
    const claves = invalidar.mock.calls.map((c) => JSON.stringify(c[0]?.queryKey));
    expect(claves).toContain(JSON.stringify(['monitoreo', 'estaciones']));
    expect(claves).toContain(JSON.stringify(['estaciones']));
    // La lista ya la muestra bloqueada, con su motivo y «Desbloquear».
    expect(await within(tarjeta('Grifo Central')).findByRole('button', { name: 'Desbloquear Grifo Central' })).toBeInTheDocument();
    expect(tarjeta('Grifo Central')).toHaveTextContent('Inspección');
  });

  it('desbloquear pide confirmación y envía bloquear=false', async () => {
    const api = preparar('DUENO');
    aceptarBloqueo(api, 2);
    montar('/estaciones');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Desbloquear Grifo Norte' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Desbloquear estación' });
    expect(dialogo).toHaveTextContent('¿Desbloquear Grifo Norte? Ya se podrá vender y abrir cajas.');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Cancelar' }));
    expect(api.envios).toHaveLength(0);
    await usuario.click(screen.getByRole('button', { name: 'Desbloquear Grifo Norte' }));
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Desbloquear estación' })).getByRole('button', { name: 'Sí, desbloquear' }));
    await waitFor(() => expect(api.envios).toEqual([{ ruta: '/estaciones/2/bloqueo', cuerpo: { bloquear: false } }]));
    expect(await screen.findByText('Grifo Norte: desbloqueada, ya se puede vender.')).toBeInTheDocument();
  });

  it('un rechazo de la API al bloquear deja abierto el diálogo con el motivo escrito y muestra el mensaje ahí', async () => {
    const api = preparar('DUENO');
    servidor.use(
      http.post(`${BASE}/api/v1/estaciones/1/bloqueo`, () => {
        api.envios.push({ ruta: '/estaciones/1/bloqueo', cuerpo: null });
        return HttpResponse.json({ title: 'Regla de negocio', detail: 'No se puede bloquear: hay una venta en curso' }, { status: 422 });
      }),
    );
    montar('/estaciones');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Bloqueo de emergencia de Grifo Central' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Bloqueo de emergencia' });
    await usuario.type(within(dialogo).getByLabelText('Motivo'), 'Prueba');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Bloquear estación' }));
    expect(await within(dialogo).findByRole('alert')).toHaveTextContent('No se puede bloquear: hay una venta en curso');
    expect(dialogo).toHaveAttribute('open');
    expect(within(dialogo).getByLabelText('Motivo')).toHaveValue('Prueba');
    // Corregir y reintentar no obliga a escribir el motivo otra vez.
    expect(api.envios).toHaveLength(1);
  });

  it('si otra persona bloquea la estación con el diálogo de bloqueo abierto, no se vuelve «Sí, desbloquear»', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const api = preparar('DUENO', EMPRESA, true);
    aceptarBloqueo(api, 1);
    montar('/estaciones');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Bloqueo de emergencia de Grifo Central' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Bloqueo de emergencia' });
    await usuario.type(within(dialogo).getByLabelText('Motivo'), 'Fuga');
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open');
    await screen.findByText('En vivo');

    // El dueño bloquea desde su app: llega el aviso y la lista ya la trae bloqueada.
    api.estaciones[0]!.bloqueada = true;
    api.estaciones[0]!.bloqueoMotivo = 'Corte de luz';
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 6000 });
    FuenteFalsa.todas[0]!.emitir('bloqueo');
    expect(await screen.findByText('Otra persona ya bloqueó Grifo Central; no se hizo nada.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Sí, desbloquear' })).not.toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: 'Desbloquear estación' })).not.toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: 'Bloqueo de emergencia' })).not.toBeInTheDocument();
    expect(api.envios).toHaveLength(0);
  });

  it('si otra persona desbloquea con la confirmación de desbloqueo abierta, no se vuelve el formulario de bloqueo', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const api = preparar('DUENO', EMPRESA, true);
    aceptarBloqueo(api, 2);
    montar('/estaciones');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Desbloquear Grifo Norte' }));
    await screen.findByRole('dialog', { name: 'Desbloquear estación' });
    await waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    FuenteFalsa.todas[0]!.emitir('open');
    await screen.findByText('En vivo');

    api.estaciones[1]!.bloqueada = false;
    api.estaciones[1]!.bloqueoMotivo = null;
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 6000 });
    FuenteFalsa.todas[0]!.emitir('bloqueo');
    expect(await screen.findByText('Otra persona ya desbloqueó Grifo Norte; no se hizo nada.')).toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: 'Bloqueo de emergencia' })).not.toBeInTheDocument();
    expect(api.envios).toHaveLength(0);
  });

  it('el aviso «bloqueo» actualiza la lista y, tras bloquear aquí, el Resumen muestra la pastilla «Estación bloqueada»', async () => {
    vi.stubGlobal('EventSource', FuenteFalsa);
    const api = preparar('DUENO', EMPRESA, true);
    aceptarBloqueo(api, 1);
    const enrutador = montar('/');
    // El Resumen primero: su monitoreo queda en la caché, sin bloqueo.
    expect(await screen.findByRole('heading', { level: 2, name: 'Grifo Central' })).toBeInTheDocument();
    expect(screen.queryByText('Estación bloqueada')).not.toBeInTheDocument();
    const usuario = userEvent.setup();
    await enrutador.navigate('/estaciones');
    await usuario.click(await screen.findByRole('button', { name: 'Bloqueo de emergencia de Grifo Central' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Bloqueo de emergencia' });
    await usuario.type(within(dialogo).getByLabelText('Motivo'), 'Fuga');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Bloquear estación' }));
    await screen.findByText('Grifo Central: bloqueada, no se puede vender.');

    await enrutador.navigate('/');
    expect(await screen.findByText('Estación bloqueada')).toBeInTheDocument();
    expect(screen.getByText('Fuga')).toBeInTheDocument();

    // Otro usuario desbloquea desde su app: el aviso `bloqueo` actualiza el Resumen sin tocar nada.
    await waitFor(() => expect(FuenteFalsa.todas.length).toBeGreaterThan(0));
    const fuente = FuenteFalsa.todas.at(-1)!;
    fuente.emitir('open');
    const antes = api.monitoreo;
    api.estaciones[0]!.bloqueada = false;
    vi.useFakeTimers({ toFake: ['Date'], now: Date.now() + 6000 });
    fuente.emitir('bloqueo');
    await waitFor(() => expect(api.monitoreo).toBeGreaterThan(antes));
    await waitFor(() => expect(screen.queryByText('Estación bloqueada')).not.toBeInTheDocument());
  });
});
