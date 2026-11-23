import { MutationObserver } from '@tanstack/react-query';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const INGRESO_1 = {
  sesionId: 90,
  usuarioId: 5,
  nombre: 'Jorge Huamán',
  terminalId: 12,
  terminalCodigo: 'T-02',
  terminalNombre: 'Terminal 2',
  estacionId: 1,
  estacionCodigo: 'E1',
  islaCodigo: 'I-01',
  desde: '2026-11-23T13:30:00Z',
};
const INGRESO_2 = { ...INGRESO_1, sesionId: 91, usuarioId: 6, nombre: 'Rosa Díaz', terminalId: 13, terminalCodigo: 'T-OF', terminalNombre: 'Oficina', islaCodigo: undefined };
const EQUIPO = { id: 7, referencia: 'PC caja isla 2', creadaEn: '2026-11-23T14:05:00Z', venceEn: '2026-11-23T14:35:00Z' };
const TERMINALES = [
  { id: 12, estacionId: 1, estacionCodigo: 'E1', islaCodigo: 'I-01', codigo: 'T-02', nombre: 'Terminal 2', numero: 2, activada: true, activo: true },
  { id: 11, estacionId: 1, estacionCodigo: 'E1', islaCodigo: 'I-01', codigo: 'T-01', nombre: 'Terminal 1', numero: 1, activada: false, activo: true },
  { id: 13, estacionId: 1, estacionCodigo: 'E1', codigo: 'T-OF', nombre: 'Oficina', activada: false, activo: true },
  { id: 14, estacionId: 1, estacionCodigo: 'E1', islaCodigo: 'I-02', codigo: 'T-03', nombre: 'Terminal 3', numero: 1, activada: false, activo: false },
];

type Envio = { ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN') {
  const estado = {
    ingresos: [INGRESO_1, INGRESO_2] as unknown[],
    equipos: [EQUIPO] as unknown[],
    envios: [] as Envio[],
    pedidos: { ingresos: 0, equipos: 0 },
  };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/terminales`, () => HttpResponse.json(TERMINALES)),
    http.get(`${BASE}/api/v1/terminales/solicitudes`, () => {
      estado.pedidos.ingresos += 1;
      return HttpResponse.json(estado.ingresos);
    }),
    http.get(`${BASE}/api/v1/terminales/activaciones`, () => {
      estado.pedidos.equipos += 1;
      return HttpResponse.json(estado.equipos);
    }),
  );
  return estado;
}

function aceptar(estado: ReturnType<typeof preparar>, ruta: string, respuesta: () => Response) {
  servidor.use(
    http.post(`${BASE}/api/v1${ruta}`, async ({ request }) => {
      estado.envios.push({ ruta, cuerpo: await request.json().catch(() => null) });
      return respuesta();
    }),
  );
}

const enlaceDelMenu = () => screen.getByRole('link', { name: /^Solicitudes de ingreso/ });

describe('Solicitudes', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('lista los ingresos por aprobar y los equipos que piden activarse, y el menú cuenta los dos', async () => {
    preparar();
    montar('/solicitudes');
    expect(await screen.findByRole('heading', { level: 1, name: 'Solicitudes de ingreso' })).toBeInTheDocument();
    const ingresos = await screen.findByRole('region', { name: 'Ingresos por aprobar' });
    const jorge = within(ingresos).getByRole('rowheader', { name: 'Jorge Huamán' }).closest('tr')!;
    expect(jorge).toHaveTextContent('T-02 · Terminal 2 · E1');
    expect(jorge).toHaveTextContent('I-01');
    expect(within(jorge).getByRole('button', { name: 'Aprobar el ingreso de Jorge Huamán' })).toBeInTheDocument();
    expect(within(jorge).getByRole('button', { name: 'Rechazar el ingreso de Jorge Huamán' })).toBeInTheDocument();
    // Sin isla es la oficina.
    expect(within(within(ingresos).getByRole('rowheader', { name: 'Rosa Díaz' }).closest('tr')!).getByText('Oficina', { selector: 'td' })).toBeInTheDocument();

    const equipos = await screen.findByRole('region', { name: 'Equipos que piden activarse' });
    const fila = within(equipos).getByRole('rowheader', { name: 'N.º 7' }).closest('tr')!;
    expect(fila).toHaveTextContent('PC caja isla 2');
    // Tres solicitudes en total: dos ingresos y un equipo.
    await waitFor(() => expect(enlaceDelMenu()).toHaveTextContent('3 pendientes'));
    expect(enlaceDelMenu()).toHaveAttribute('aria-current', 'page');
  });

  it('el DUENO no ve la sección en el menú ni el contador, y la página lo dice sin pedir nada', async () => {
    const api = preparar('DUENO');
    montar('/solicitudes');
    expect(await screen.findByText('Solo el administrador puede atender las solicitudes de ingreso.')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /Solicitudes de ingreso/ })).not.toBeInTheDocument();
    expect(screen.queryByText(/pendientes/)).not.toBeInTheDocument();
    expect(api.pedidos).toEqual({ ingresos: 0, equipos: 0 });
  });

  it('aprobar un ingreso pide confirmación, lo quita de la lista, baja el contador y se anuncia con role="status"', async () => {
    const api = preparar();
    aceptar(api, '/terminales/sesiones/90/aprobar', () => {
      api.ingresos = [INGRESO_2];
      return HttpResponse.json({ id: 90, nombre: 'Jorge Huamán', terminalCodigo: 'T-02', estado: 'APROBADA' });
    });
    montar('/solicitudes');
    const usuario = userEvent.setup();
    await waitFor(() => expect(enlaceDelMenu()).toHaveTextContent('3 pendientes'));
    await usuario.click(await screen.findByRole('button', { name: 'Aprobar el ingreso de Jorge Huamán' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Aprobar ingreso' });
    expect(dialogo).toHaveTextContent('¿Aprobar el ingreso de Jorge Huamán a la terminal T-02? Entra a trabajar ahora mismo.');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, aprobar' }));

    await waitFor(() => expect(api.envios).toEqual([{ ruta: '/terminales/sesiones/90/aprobar', cuerpo: null }]));
    const aviso = await screen.findByText('Jorge Huamán ya puede trabajar en la terminal T-02.');
    expect(aviso.closest('[role="status"]')).not.toBeNull();
    await waitFor(() => expect(screen.queryByRole('rowheader', { name: 'Jorge Huamán' })).not.toBeInTheDocument());
    await waitFor(() => expect(enlaceDelMenu()).toHaveTextContent('2 pendientes'));
  });

  it('cancelar la confirmación no envía nada', async () => {
    const api = preparar();
    montar('/solicitudes');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Aprobar el ingreso de Jorge Huamán' }));
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Aprobar ingreso' })).getByRole('button', { name: 'Cancelar' }));
    expect(api.envios).toHaveLength(0);
  });

  it('rechazar un ingreso envía el motivo escrito y lo quita de la lista', async () => {
    const api = preparar();
    aceptar(api, '/terminales/sesiones/91/rechazar', () => {
      api.ingresos = [INGRESO_1];
      return HttpResponse.json({ id: 91, nombre: 'Rosa Díaz', estado: 'RECHAZADA' });
    });
    montar('/solicitudes');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Rechazar el ingreso de Rosa Díaz' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Rechazar ingreso' });
    await usuario.type(within(dialogo).getByLabelText('Motivo (opcional)'), 'Sin turno hoy');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, rechazar' }));
    await waitFor(() => expect(api.envios).toEqual([{ ruta: '/terminales/sesiones/91/rechazar', cuerpo: { motivo: 'Sin turno hoy' } }]));
    expect(await screen.findByText('Se rechazó el ingreso de Rosa Díaz.')).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole('rowheader', { name: 'Rosa Díaz' })).not.toBeInTheDocument());
  });

  it('si otro administrador ya la atendió, el 409 se muestra y la lista se vuelve a pedir sin fila fantasma', async () => {
    const api = preparar();
    aceptar(api, '/terminales/sesiones/90/aprobar', () => {
      // El otro administrador la aprobó primero: ya no está pendiente.
      api.ingresos = [INGRESO_2];
      return HttpResponse.json({ title: 'Conflicto', detail: 'La solicitud ya fue atendida' }, { status: 409 });
    });
    montar('/solicitudes');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Aprobar el ingreso de Jorge Huamán' }));
    const antes = api.pedidos.ingresos;
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Aprobar ingreso' })).getByRole('button', { name: 'Sí, aprobar' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('La solicitud ya fue atendida');
    await waitFor(() => expect(api.pedidos.ingresos).toBeGreaterThan(antes));
    await waitFor(() => expect(screen.queryByRole('rowheader', { name: 'Jorge Huamán' })).not.toBeInTheDocument());
    expect(screen.getByRole('rowheader', { name: 'Rosa Díaz' })).toBeInTheDocument();
    await waitFor(() => expect(enlaceDelMenu()).toHaveTextContent('2 pendientes'));
  });

  it('aprobar un equipo exige elegir la terminal (solo las activas con número) y muestra el código una sola vez', async () => {
    const api = preparar();
    aceptar(api, '/terminales/activaciones/7/aprobar', () => {
      api.equipos = [];
      return HttpResponse.json({
        solicitudId: 7,
        codigo: 'K7M4Q2',
        venceEn: '2026-11-23T14:55:00-05:00',
        terminalCodigo: 'T-02',
        terminalNombre: 'Terminal 2',
        islaCodigo: 'I-01',
        reemplaza: true,
      });
    });
    // El observador enlaza `reset` al crearse: el espía va antes de montar la página.
    const reiniciar = vi.spyOn(MutationObserver.prototype, 'reset');
    montar('/solicitudes');
    const usuario = userEvent.setup();
    const equipos = await screen.findByRole('region', { name: 'Equipos que piden activarse' });
    const selector = within(equipos).getByLabelText('Terminal para PC caja isla 2');
    // Solo T-01 y T-02 (activas y con número), por número; la que ya tiene equipo avisa que lo reemplaza.
    expect(within(selector).getAllByRole('option').map((o) => o.textContent)).toEqual([
      '— Elige la terminal —',
      'T-01 · Terminal 1 · E1',
      'T-02 · Terminal 2 · E1 (reemplaza al equipo actual)',
    ]);

    await usuario.click(within(equipos).getByRole('button', { name: 'Aprobar el equipo PC caja isla 2' }));
    expect(await within(equipos).findByRole('alert')).toHaveTextContent('Elige la terminal del equipo.');
    expect(screen.queryByRole('dialog', { name: 'Activar equipo' })).not.toBeInTheDocument();
    expect(api.envios).toHaveLength(0);

    await usuario.selectOptions(selector, '12');
    expect(within(equipos).queryByRole('alert')).not.toBeInTheDocument();
    await usuario.click(within(equipos).getByRole('button', { name: 'Aprobar el equipo PC caja isla 2' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Activar equipo' });
    expect(dialogo).toHaveTextContent('¿Activar «PC caja isla 2» como la terminal T-02?');
    expect(dialogo).toHaveTextContent('El equipo que está en esa terminal dejará de servir cuando se use el código.');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, activar' }));

    await waitFor(() => expect(api.envios).toEqual([{ ruta: '/terminales/activaciones/7/aprobar', cuerpo: { terminalId: 12 } }]));
    const codigo = await screen.findByRole('status', { name: 'Código de activación' });
    expect(codigo).toHaveTextContent('K7M4Q2');
    expect(codigo).toHaveTextContent('terminal T-02');
    expect(codigo).toHaveTextContent('no se vuelve a mostrar');
    // Al ocultarlo, el código también sale de la memoria de la mutación (no solo de la pantalla).
    await usuario.click(screen.getByRole('button', { name: 'Ocultar el código' }));
    expect(screen.queryByText('K7M4Q2')).not.toBeInTheDocument();
    expect(reiniciar).toHaveBeenCalled();
    await waitFor(() => expect(screen.queryByRole('rowheader', { name: 'N.º 7' })).not.toBeInTheDocument());
    await waitFor(() => expect(enlaceDelMenu()).toHaveTextContent('2 pendientes'));
  });

  it('rechazar un equipo envía el motivo y lo quita', async () => {
    const api = preparar();
    aceptar(api, '/terminales/activaciones/7/rechazar', () => {
      api.equipos = [];
      return new HttpResponse(null, { status: 204 });
    });
    montar('/solicitudes');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Rechazar el equipo PC caja isla 2' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Rechazar equipo' });
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, rechazar' }));
    await waitFor(() => expect(api.envios).toEqual([{ ruta: '/terminales/activaciones/7/rechazar', cuerpo: { motivo: '' } }]));
    expect(await screen.findByText('Se rechazó la activación del equipo.')).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole('rowheader', { name: 'N.º 7' })).not.toBeInTheDocument());
  });

  it('sin solicitudes lo dice en cada tabla y el menú no muestra contador', async () => {
    const api = preparar();
    api.ingresos = [];
    api.equipos = [];
    montar('/solicitudes');
    expect(await screen.findByText('No hay ingresos por aprobar.')).toBeInTheDocument();
    expect(screen.getByText('Ningún equipo pide activarse.')).toBeInTheDocument();
    expect(enlaceDelMenu()).not.toHaveTextContent('pendientes');
  });
});
