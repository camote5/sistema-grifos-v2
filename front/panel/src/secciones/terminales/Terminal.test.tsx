import { QueryClient } from '@tanstack/react-query';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const OCUPANTE = { sesionId: 90, usuarioId: 5, username: 'rosa', nombre: 'Rosa Díaz', desde: '2026-11-23T13:00:00Z', pendiente: false };
const TERMINAL = {
  id: 11,
  estacionId: 1,
  estacionCodigo: 'E1',
  islaId: 1,
  islaCodigo: 'I-01',
  codigo: 'T-01',
  nombre: 'Terminal 1',
  numero: 1,
  activada: true,
  activadaEn: '2026-11-20T14:00:00Z',
  activo: true,
  ocupante: OCUPANTE,
};
const EQUIPOS = [
  {
    solicitudId: 7,
    referencia: 'PC caja isla 1',
    estado: 'VINCULADO',
    aprobadaPor: 'ana',
    aprobadaEn: '2026-11-20T13:50:00Z',
    activadaEn: '2026-11-20T14:00:00Z',
  },
  {
    solicitudId: 5,
    referencia: 'Laptop vieja',
    estado: 'REEMPLAZADO',
    aprobadaPor: 'ana',
    aprobadaEn: '2026-10-01T13:50:00Z',
    activadaEn: '2026-10-01T14:00:00Z',
  },
  {
    solicitudId: 3,
    referencia: 'Tablet prueba',
    estado: 'DESVINCULADO',
    aprobadaEn: '2026-09-01T13:50:00Z',
    activadaEn: '2026-09-01T14:00:00Z',
    desvinculadoPor: 'ana',
    desvinculadoEn: '2026-09-05T13:50:00Z',
  },
];
const SESIONES = [
  { id: 90, username: 'rosa', nombre: 'Rosa Díaz', inicio: '2026-11-23T13:00:00Z', vigente: true, estado: 'APROBADA' },
  { id: 80, username: 'jorge', nombre: 'Jorge Huamán', inicio: '2026-11-22T13:00:00Z', fin: '2026-11-22T21:00:00Z', motivoFin: 'SALIDA', vigente: false, estado: 'APROBADA' },
  { id: 81, username: 'luis', nombre: 'Luis Ríos', inicio: '2026-11-22T10:00:00Z', fin: '2026-11-22T10:01:00Z', motivoFin: 'RECHAZADA', vigente: false, estado: 'RECHAZADA', motivoRechazo: 'Sin turno hoy' },
  { id: 82, username: 'mia', nombre: 'Mía Soto', inicio: '2026-11-23T14:00:00Z', vigente: false, estado: 'PENDIENTE' },
];

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN') {
  const estado = { terminal: { ...TERMINAL } as Record<string, unknown>, detalles: 0, equipos: 0, sesiones: [] as URLSearchParams[], envios: [] as Envio[] };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/terminales/11`, () => {
      estado.detalles += 1;
      return HttpResponse.json(estado.terminal);
    }),
    http.get(`${BASE}/api/v1/terminales/11/equipos`, () => {
      estado.equipos += 1;
      return HttpResponse.json(estado.terminal.activada ? EQUIPOS : EQUIPOS.map((e) => ({ ...e, estado: e.estado === 'VINCULADO' ? 'DESVINCULADO' : e.estado })));
    }),
    http.get(`${BASE}/api/v1/terminales/11/sesiones`, ({ request }) => {
      const parametros = new URL(request.url).searchParams;
      estado.sesiones.push(parametros);
      const desde = parametros.get('desde');
      const hasta = parametros.get('hasta');
      if (desde && hasta && new Date(hasta).getTime() - new Date(desde).getTime() > 31 * 86_400_000) {
        return HttpResponse.json({ title: 'Rango no válido', detail: 'El rango no puede pasar de 31 días' }, { status: 422 });
      }
      return HttpResponse.json(SESIONES);
    }),
  );
  return estado;
}

function aceptar(estado: ReturnType<typeof preparar>, metodo: 'put' | 'post', ruta: string, respuesta: () => Response) {
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      estado.envios.push({ metodo: metodo.toUpperCase(), ruta, cuerpo: await request.json().catch(() => null) });
      return respuesta();
    }),
  );
}

/** Las claves que se mandaron invalidar, para comprobar que el Resumen (monitoreo) se entera. */
const clavesInvalidadas = (espia: { mock: { calls: Array<Array<unknown>> } }) =>
  espia.mock.calls.map((c) => JSON.stringify((c[0] as { queryKey?: unknown } | undefined)?.queryKey));
const MONITOREO = JSON.stringify(['monitoreo', 'estaciones']);

describe('Terminal', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('muestra el ocupante, el equipo, los equipos que tuvo y los inicios de sesión con su estado', async () => {
    const api = preparar();
    montar('/terminales/11');
    expect(await screen.findByRole('heading', { level: 1, name: 'Terminal T-01' })).toBeInTheDocument();
    expect(screen.getByText(/Terminal 1 · Isla I-01 · Estación E1/)).toBeInTheDocument();
    const ahora = screen.getByRole('region', { name: 'Ahora trabajando' });
    expect(ahora).toHaveTextContent('Rosa Díaz');
    expect(within(ahora).getByRole('button', { name: 'Sacar al operador' })).toBeInTheDocument();
    const equipo = await screen.findByRole('region', { name: 'Equipo vinculado' });
    await waitFor(() => expect(equipo).toHaveTextContent('PC caja isla 1'));
    expect(within(equipo).getByRole('button', { name: 'Desvincular equipo' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Desactivar' })).toBeInTheDocument();

    const tablaEquipos = await screen.findByRole('region', { name: 'Equipos que tuvo la terminal' });
    expect(within(tablaEquipos).getAllByRole('row')).toHaveLength(4);
    const tablet = within(tablaEquipos).getByRole('rowheader', { name: 'Tablet prueba' }).closest('tr')!;
    expect(within(tablet).getByText('Desvinculado')).toBeInTheDocument();
    expect(tablet).toHaveTextContent('por ana');
    expect(within(within(tablaEquipos).getByRole('rowheader', { name: 'Laptop vieja' }).closest('tr')!).getByText('Reemplazado')).toBeInTheDocument();

    const tablaSesiones = await screen.findByRole('region', { name: 'Inicios de sesión en la terminal' });
    const fila = (nombre: string) => within(tablaSesiones).getByRole('rowheader', { name: new RegExp(nombre) }).closest('tr')!;
    expect(within(fila('Rosa')).getByText('Trabajando')).toBeInTheDocument();
    expect(within(fila('Rosa')).getByText('—')).toBeInTheDocument();
    expect(within(fila('Jorge')).getByText('Salió')).toBeInTheDocument();
    expect(fila('Luis')).toHaveTextContent('Rechazado Sin turno hoy');
    expect(within(fila('Mía')).getByText('Espera aprobación')).toBeInTheDocument();
    // Sin fechas no se manda ninguna: la API da los últimos 7 días.
    expect(api.sesiones[0]!.has('desde')).toBe(false);
    expect(api.sesiones[0]!.has('hasta')).toBe(false);
  });

  it('el DUENO ve el detalle sin botones de acción', async () => {
    preparar('DUENO');
    montar('/terminales/11');
    await screen.findByRole('heading', { level: 1, name: 'Terminal T-01' });
    await screen.findByRole('region', { name: 'Inicios de sesión en la terminal' });
    for (const nombre of ['Activar', 'Desactivar', 'Sacar al operador', 'Desvincular equipo']) {
      expect(screen.queryByRole('button', { name: nombre })).not.toBeInTheDocument();
    }
    expect(screen.getByRole('region', { name: 'Ahora trabajando' })).toHaveTextContent('Rosa Díaz');
  });

  it('un rango de 40 días muestra el 422 de la API y el período queda en la URL', async () => {
    const api = preparar();
    const enrutador = montar('/terminales/11');
    const usuario = userEvent.setup();
    await screen.findByRole('region', { name: 'Inicios de sesión en la terminal' });
    await usuario.type(screen.getByLabelText('Desde'), '2026-10-01');
    await usuario.type(screen.getByLabelText('Hasta'), '2026-11-10');
    await usuario.click(screen.getByRole('button', { name: 'Ver' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('El rango no puede pasar de 31 días');
    expect(enrutador.state.location.search).toBe('?desde=2026-10-01&hasta=2026-11-10');
    expect(api.sesiones.at(-1)!.get('desde')).toBe('2026-10-01');
    expect(api.sesiones.at(-1)!.get('hasta')).toBe('2026-11-10');

    // Un rango válido quita el mensaje.
    await usuario.clear(screen.getByLabelText('Desde'));
    await usuario.type(screen.getByLabelText('Desde'), '2026-11-01');
    await usuario.click(screen.getByRole('button', { name: 'Ver' }));
    expect(await screen.findByRole('region', { name: 'Inicios de sesión en la terminal' })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('desvincular pide confirmación con la consecuencia, no hace nada al cancelar y al confirmar vuelve a pedir el detalle', async () => {
    const api = preparar();
    aceptar(api, 'post', '/terminales/11/desvincular', () => {
      api.terminal = { ...TERMINAL, activada: false, activadaEn: null, ocupante: null };
      return HttpResponse.json(api.terminal);
    });
    const invalidar = vi.spyOn(QueryClient.prototype, 'invalidateQueries');
    montar('/terminales/11');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Desvincular equipo' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Desvincular equipo' });
    expect(dialogo).toHaveTextContent('Su navegador ya no podrá entrar y se cerrará la sesión abierta.');
    expect(dialogo).toHaveTextContent('Rosa Díaz está trabajando ahora y saldrá de la terminal.');

    await usuario.click(within(dialogo).getByRole('button', { name: 'Cancelar' }));
    expect(api.envios).toHaveLength(0);
    const detallesAntes = api.detalles;

    await usuario.click(screen.getByRole('button', { name: 'Desvincular equipo' }));
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Desvincular equipo' })).getByRole('button', { name: 'Sí, desvincular' }));
    await waitFor(() => expect(api.envios).toEqual([{ metodo: 'POST', ruta: '/terminales/11/desvincular', cuerpo: null }]));
    // El resultado se anuncia y el detalle se ve sin recargar: sin equipo y sin operador.
    expect(await screen.findByText(/Se desvinculó el equipo\. La terminal queda sin activar/)).toBeInTheDocument();
    expect(screen.getByText(/Se desvinculó el equipo/).closest('[role="status"]')).not.toBeNull();
    await waitFor(() => expect(api.detalles).toBeGreaterThan(detallesAntes));
    // El Resumen muestra el ocupante de cada terminal: también se vuelve a pedir.
    expect(clavesInvalidadas(invalidar)).toContain(MONITOREO);
    expect(await screen.findByText('Ninguno')).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Ahora trabajando' })).toHaveTextContent('Nadie');
    expect(screen.queryByRole('button', { name: 'Desvincular equipo' })).not.toBeInTheDocument();
  });

  it('un 409 al desvincular se muestra tal cual y el detalle se vuelve a pedir', async () => {
    const api = preparar();
    aceptar(api, 'post', '/terminales/11/desvincular', () =>
      HttpResponse.json({ title: 'Conflicto', detail: 'La terminal ya no tiene equipo vinculado' }, { status: 409 }),
    );
    montar('/terminales/11');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Desvincular equipo' }));
    const antes = api.detalles;
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Desvincular equipo' })).getByRole('button', { name: 'Sí, desvincular' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('La terminal ya no tiene equipo vinculado');
    await waitFor(() => expect(api.detalles).toBeGreaterThan(antes));
  });

  it('«Sacar al operador» confirma y cierra la sesión del operador', async () => {
    const api = preparar();
    aceptar(api, 'post', '/terminales/sesiones/90/cerrar', () => {
      api.terminal = { ...TERMINAL, ocupante: null };
      return HttpResponse.json({ id: 90, estado: 'APROBADA' });
    });
    const invalidar = vi.spyOn(QueryClient.prototype, 'invalidateQueries');
    montar('/terminales/11');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Sacar al operador' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Sacar al operador' });
    expect(dialogo).toHaveTextContent('¿Sacar a Rosa Díaz de la terminal T-01?');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, sacar al operador' }));
    await waitFor(() => expect(api.envios).toHaveLength(1));
    expect(clavesInvalidadas(invalidar)).toContain(MONITOREO);
    expect(await screen.findByText('Se cerró la sesión del operador en esta terminal.')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('region', { name: 'Ahora trabajando' })).toHaveTextContent('Nadie'));
  });

  it('«Desactivar» pide confirmación con la consecuencia, no hace nada al cancelar y al confirmar envía el nombre y la isla que ya tiene', async () => {
    const api = preparar();
    aceptar(api, 'put', '/terminales/11', () => {
      api.terminal = { ...TERMINAL, activo: false, ocupante: null };
      return HttpResponse.json(api.terminal);
    });
    const invalidar = vi.spyOn(QueryClient.prototype, 'invalidateQueries');
    montar('/terminales/11');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Desactivar' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Desactivar terminal' });
    expect(dialogo).toHaveTextContent('¿Desactivar la terminal T-01? Se cierran las sesiones abiertas en ella y no se podrá usar hasta activarla de nuevo.');
    expect(dialogo).toHaveTextContent('Rosa Díaz está trabajando ahora y saldrá de la terminal.');
    await usuario.click(within(dialogo).getByRole('button', { name: 'Cancelar' }));
    expect(api.envios).toHaveLength(0);

    await usuario.click(screen.getByRole('button', { name: 'Desactivar' }));
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Desactivar terminal' })).getByRole('button', { name: 'Sí, desactivar' }));
    await waitFor(() => expect(api.envios).toEqual([{ metodo: 'PUT', ruta: '/terminales/11', cuerpo: { nombre: 'Terminal 1', islaId: 1, activo: false } }]));
    expect(await screen.findByText('La terminal T-01 quedó inactiva.')).toBeInTheDocument();
    expect(clavesInvalidadas(invalidar)).toContain(MONITOREO);
    expect(await screen.findByRole('button', { name: 'Activar' })).toBeInTheDocument();
  });

  it('«Activar» no pide confirmación', async () => {
    const api = preparar();
    api.terminal = { ...TERMINAL, activo: false, ocupante: null };
    aceptar(api, 'put', '/terminales/11', () => HttpResponse.json({ ...TERMINAL, ocupante: null }));
    montar('/terminales/11');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Activar' }));
    await waitFor(() => expect(api.envios).toHaveLength(1));
    expect(api.envios[0]!.cuerpo).toEqual({ nombre: 'Terminal 1', islaId: 1, activo: true });
  });

  it('«Sacar al operador» actúa sobre el operador que se vio al abrir; si cambió, lo dice y no cierra otra sesión', async () => {
    const api = preparar();
    aceptar(api, 'post', '/terminales/sesiones/90/cerrar', () => HttpResponse.json({ id: 90 }));
    aceptar(api, 'post', '/terminales/sesiones/0/cerrar', () => HttpResponse.json({ id: 0 }));
    montar('/terminales/11');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Sacar al operador' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Sacar al operador' });
    // Mientras el diálogo está abierto, Rosa se va y entra Jorge: la terminal se vuelve a pedir.
    api.terminal = { ...TERMINAL, ocupante: { ...OCUPANTE, sesionId: 95, nombre: 'Jorge Huamán', username: 'jorge' } };
    await usuario.click(within(dialogo).getByRole('button', { name: 'Sí, sacar al operador' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Ahora trabaja Jorge Huamán en esta terminal');
    expect(api.envios).toHaveLength(0);
  });

  it('desvincular distingue al operador que trabaja del que espera aprobación', async () => {
    const api = preparar();
    api.terminal = { ...TERMINAL, ocupante: { ...OCUPANTE, pendiente: true } };
    montar('/terminales/11');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Desvincular equipo' }));
    const dialogo = await screen.findByRole('dialog', { name: 'Desvincular equipo' });
    expect(dialogo).toHaveTextContent('Rosa Díaz espera la aprobación de su ingreso: se cancela.');
    expect(dialogo).not.toHaveTextContent('está trabajando ahora');
  });

  it('una terminal que no existe muestra «No encontramos esa terminal»', async () => {
    estacionesVacias();
    catalogoDeEstaciones();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
      http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
      http.get(`${BASE}/api/v1/terminales/99`, () => HttpResponse.json({ title: 'No encontrado', detail: 'No existe' }, { status: 404 })),
    );
    montar('/terminales/99');
    expect(await screen.findByText('No encontramos esa terminal')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Volver a Terminales' })).toHaveAttribute('href', '/terminales');
  });
});
