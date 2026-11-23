import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const LUIS = { id: 7, dni: '40111222', nombres: 'Luis', apellidos: 'Pérez', nombreCompleto: 'Luis Pérez', telefono: '987654321', fechaIngreso: '2026-03-02', activo: true, usuarioId: 20, username: 'lperez' };

const RESUMEN = {
  trabajadorId: 7, nombre: 'Luis Pérez', dni: '40111222', usuario: 'lperez', diasProgramados: 10, diasTrabajados: 9, diasFaltados: 1,
  minutosProgramados: 4800, minutosTrabajados: 4332, minutosExtra: 30, minutosFalta: 480, minutosTardanza: 20, tardanzas: 2,
  promedioMinutosPorDia: 481, calificacion: 'CON_OBSERVACIONES',
};

function jornada(sobrescribir: Record<string, unknown> = {}) {
  return {
    id: 301, trabajadorId: 7, fecha: '2026-11-20', turno: 'Mañana', programada: true,
    entrada: '2026-11-20T06:02:00-05:00', salida: '2026-11-20T14:10:00-05:00',
    minutosTrabajados: 488, minutosExtra: 10, minutosFalta: 0, minutosTardanza: 2, segundosTrabajados: 29280,
    estado: 'CERRADA', cierre: 'TRABAJADOR', ahora: '2026-11-23T10:00:00-05:00',
    ...sobrescribir,
  };
}

const JORNADAS = [
  jornada(),
  jornada({ id: 302, fecha: '2026-11-21', turno: 'Tarde', programada: false, entrada: '2026-11-21T14:00:00-05:00', salida: null, estado: 'ABIERTA', cierre: null, minutosTrabajados: 95 }),
  jornada({ id: 303, fecha: '2026-11-19', cierre: 'SIN_CIERRE', motivoCorreccion: null }),
  jornada({ id: 304, fecha: '2026-11-18', cierre: 'ADMINISTRADOR', motivoCorreccion: 'Olvidó marcar la salida' }),
];

type Envio = { ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN') {
  const pedidos = { jornadas: [] as URLSearchParams[], programacion: [] as URLSearchParams[], resumen: [] as URLSearchParams[], envios: [] as Envio[] };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/trabajadores/7`, () => HttpResponse.json(LUIS)),
    http.get(`${BASE}/api/v1/trabajadores/99`, () => HttpResponse.json({ title: 'No encontrado', detail: 'No existe' }, { status: 404 })),
    http.get(`${BASE}/api/v1/personal/resumen`, ({ request }) => {
      pedidos.resumen.push(new URL(request.url).searchParams);
      return HttpResponse.json([RESUMEN]);
    }),
    http.get(`${BASE}/api/v1/personal/7/jornadas`, ({ request }) => {
      pedidos.jornadas.push(new URL(request.url).searchParams);
      return HttpResponse.json(JORNADAS);
    }),
    http.get(`${BASE}/api/v1/programacion`, ({ request }) => {
      pedidos.programacion.push(new URL(request.url).searchParams);
      return HttpResponse.json([
        { trabajadorId: 3, nombre: 'Otra', dias: [{ fecha: '2026-11-23', turnoId: 1, turno: 'Mañana', trabajada: false }] },
        {
          trabajadorId: 7,
          nombre: 'Luis Pérez',
          dias: [
            { fecha: '2026-11-23', turnoId: 1, turno: 'Mañana', trabajada: true },
            { fecha: '2026-11-24', trabajada: false },
            { fecha: '2026-11-25', turnoId: 2, turno: 'Tarde', trabajada: false },
          ],
        },
      ]);
    }),
  );
  return pedidos;
}

describe('Ficha del trabajador', () => {
  beforeEach(() => {
    fingirPantalla(true);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-23T15:00:00Z'));
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('muestra datos, horario de 7 días, resumen del período y jornadas tal como las manda la API', async () => {
    const pedidos = preparar();
    montar('/personal/trabajadores/7/ficha');
    expect(await screen.findByRole('heading', { name: 'Luis Pérez' })).toBeInTheDocument();
    expect(screen.getByText(/DNI 40111222 · Teléfono 987654321 · Cuenta lperez · Ingresó el 02\/03\/2026/)).toBeInTheDocument();
    expect(await screen.findByText('24/11/2026 · Descanso')).toBeInTheDocument();
    expect(screen.getByText('23/11/2026 · Mañana')).toBeInTheDocument();
    expect(screen.getByText('25/11/2026 · Tarde')).toBeInTheDocument();
    expect(pedidos.programacion[0]!.get('desde')).toBe('2026-11-23');
    expect(pedidos.programacion[0]!.get('hasta')).toBe('2026-11-29');
    expect(pedidos.jornadas[0]!.get('desde')).toBe('2026-11-16');
    expect(pedidos.jornadas[0]!.get('hasta')).toBe('2026-11-30');

    expect(await screen.findByText('Con observaciones')).toBeInTheDocument();
    expect(screen.getByText('9 trabajados de 10 programados · 1 faltas')).toBeInTheDocument();
    expect(screen.getByText('72 h 12 min')).toBeInTheDocument();

    const tabla = within(await screen.findByRole('table', { name: 'Jornadas' }));
    const primera = tabla.getByRole('rowheader', { name: '20/11/2026' }).closest('tr')!;
    expect(within(primera).getByText('Mañana')).toBeInTheDocument();
    expect(within(primera).getByText('06:02')).toBeInTheDocument();
    expect(within(primera).getByText('14:10')).toBeInTheDocument();
    expect(within(primera).getByText('8 h 8 min')).toBeInTheDocument();
    expect(within(primera).getByText('Cerrar turno')).toBeInTheDocument();
    const abierta = tabla.getByRole('rowheader', { name: '21/11/2026' }).closest('tr')!;
    expect(within(abierta).getByText('sin programación')).toBeInTheDocument();
    expect(within(abierta).getByText('—')).toBeInTheDocument();
    expect(within(abierta).getByText('Abierta')).toBeInTheDocument();
    expect(tabla.getByText('Cerrada sola')).toBeInTheDocument();
    expect(tabla.getByText('Corregida')).toBeInTheDocument();
    expect(tabla.getByText('Olvidó marcar la salida')).toBeInTheDocument();
  });

  it('corregir sin motivo avisa y no envía; la salida antes de la entrada también', async () => {
    const pedidos = preparar();
    montar('/personal/trabajadores/7/ficha');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Corregir la jornada del 20/11/2026' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Corregir la jornada del 20/11/2026' }));
    // El formulario parte de la entrada y la salida que mandó la API.
    expect(dialogo.getByLabelText('Entrada')).toHaveValue('2026-11-20T06:02');
    expect(dialogo.getByLabelText('Salida')).toHaveValue('2026-11-20T14:10');
    await usuario.click(dialogo.getByRole('button', { name: 'Guardar corrección' }));
    expect(await dialogo.findByText('Escribe el motivo de la corrección.')).toBeInTheDocument();

    await usuario.type(dialogo.getByLabelText('Motivo'), 'Marcó tarde');
    fireEvent.change(dialogo.getByLabelText('Salida'), { target: { value: '2026-11-20T05:00' } });
    await usuario.click(dialogo.getByRole('button', { name: 'Guardar corrección' }));
    expect(await dialogo.findByText('La salida no puede ser anterior a la entrada.')).toBeInTheDocument();
    expect(pedidos.envios).toEqual([]);
  });

  it('una corrección válida envía PUT /jornadas/{id}, vuelve a pedir las jornadas y avisa', async () => {
    const pedidos = preparar();
    servidor.use(
      http.put(`${BASE}/api/v1/jornadas/301`, async ({ request }) => {
        pedidos.envios.push({ ruta: '/jornadas/301', cuerpo: await request.json() });
        return HttpResponse.json(jornada({ cierre: 'ADMINISTRADOR' }));
      }),
    );
    montar('/personal/trabajadores/7/ficha');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Corregir la jornada del 20/11/2026' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Corregir la jornada del 20/11/2026' }));
    fireEvent.change(dialogo.getByLabelText('Entrada'), { target: { value: '2026-11-20T06:00' } });
    await usuario.type(dialogo.getByLabelText('Motivo'), '  Marcó tarde  ');
    const antes = pedidos.jornadas.length;
    await usuario.click(dialogo.getByRole('button', { name: 'Guardar corrección' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(1));
    expect(pedidos.envios[0]).toEqual({
      ruta: '/jornadas/301',
      cuerpo: { entrada: '2026-11-20T06:00:00-05:00', salida: '2026-11-20T14:10:00-05:00', motivo: 'Marcó tarde' },
    });
    expect(await screen.findByText('Jornada corregida; los minutos se recalcularon.')).toBeInTheDocument();
    await waitFor(() => expect(pedidos.jornadas.length).toBeGreaterThan(antes));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Corregir la jornada del 20/11/2026' })).not.toBeInTheDocument());
  });

  it('si la API rechaza la corrección (422) muestra su motivo y deja el formulario abierto', async () => {
    preparar();
    servidor.use(
      http.put(`${BASE}/api/v1/jornadas/301`, () =>
        HttpResponse.json({ title: 'Operación no permitida', status: 422, detail: 'No se corrige una jornada con una salida futura' }, { status: 422 }),
      ),
    );
    montar('/personal/trabajadores/7/ficha');
    const usuario = userEvent.setup();
    await usuario.click(await screen.findByRole('button', { name: 'Corregir la jornada del 20/11/2026' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Corregir la jornada del 20/11/2026' }));
    await usuario.type(dialogo.getByLabelText('Motivo'), 'Prueba');
    await usuario.click(dialogo.getByRole('button', { name: 'Guardar corrección' }));
    expect(await dialogo.findByText('No se corrige una jornada con una salida futura')).toBeInTheDocument();
    expect(dialogo.getByLabelText('Motivo')).toHaveValue('Prueba');
  });

  it('un período «Desde» posterior a «Hasta» avisa y no pide las jornadas', async () => {
    const pedidos = preparar();
    montar('/personal/trabajadores/7/ficha?desde=2026-11-20&hasta=2026-11-10');
    await screen.findByRole('heading', { name: 'Luis Pérez' });
    expect(await screen.findByText('La fecha «Desde» no puede ser posterior a «Hasta».')).toBeInTheDocument();
    expect(pedidos.jornadas).toEqual([]);
    expect(pedidos.resumen).toEqual([]);
  });

  it('el período de la ficha va en la URL', async () => {
    const pedidos = preparar();
    const enrutador = montar('/personal/trabajadores/7/ficha');
    await screen.findByRole('heading', { name: 'Luis Pérez' });
    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-01' } });
    fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-15' } });
    await userEvent.setup().click(screen.getByRole('button', { name: 'Ver' }));
    await waitFor(() => expect(enrutador.state.location.search).toBe('?desde=2026-11-01&hasta=2026-11-15'));
    await waitFor(() => expect(pedidos.jornadas.some((p) => p.get('desde') === '2026-11-01')).toBe(true));
  });

  it('un trabajador sin control de horas lo dice; uno inexistente, no se encontró', async () => {
    preparar();
    servidor.use(http.get(`${BASE}/api/v1/personal/resumen`, () => HttpResponse.json([])));
    montar('/personal/trabajadores/7/ficha');
    expect(await screen.findByText('Sin control de horas: no tiene una cuenta de operador activa.')).toBeInTheDocument();
  });

  it('un trabajador inexistente dice que no se encontró', async () => {
    preparar();
    montar('/personal/trabajadores/99/ficha');
    expect(await screen.findByText('No encontramos a ese trabajador')).toBeInTheDocument();
  });

  it('el DUENO no ve la ficha ni se piden jornadas', async () => {
    const pedidos = preparar('DUENO');
    montar('/personal/trabajadores/7/ficha');
    expect(await screen.findByText('Solo el administrador puede ver la ficha del trabajador.')).toBeInTheDocument();
    expect(pedidos.jornadas).toEqual([]);
    expect(screen.queryByRole('table', { name: 'Jornadas' })).not.toBeInTheDocument();
  });
});
