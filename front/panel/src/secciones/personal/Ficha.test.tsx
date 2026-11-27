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

function contrato(sobrescribir: Record<string, unknown> = {}) {
  return {
    id: 41, tipo: 'PLAZO_FIJO', planilla: 'PLANILLA', cargo: 'Operador de playa', fechaInicio: '2026-06-01', fechaFin: '2026-12-10',
    finEfectivo: '2026-12-10', duracionMeses: 6, estado: 'VIGENTE', venceEnDias: 17, vencePronto: true,
    observacion: 'Renovación', registradoPor: 'admin', ...sobrescribir,
  };
}

const ANTERIOR = contrato({
  id: 40, tipo: 'PRACTICAS', planilla: 'CONVENIO_FORMATIVO', cargo: 'Practicante', fechaInicio: '2026-03-02', fechaFin: '2026-05-31',
  finEfectivo: '2026-05-31', duracionMeses: 3, estado: 'VENCIDO', venceEnDias: null, vencePronto: false,
});

const HISTORIAL = {
  trabajadorId: 7, nombre: 'Luis Pérez', fechaIngreso: '2026-03-02', desde: '2026-03-02', hasta: '2026-11-23', diasComoEmpleado: 267,
  contratoVigente: contrato(),
  total: { ...RESUMEN, diasProgramados: 210, diasTrabajados: 201, diasFaltados: 9, tardanzas: 14, calificacion: 'EN_RIESGO' },
  porContrato: [
    { contrato: contrato(), resumen: { ...RESUMEN, diasProgramados: 150, diasTrabajados: 146, diasFaltados: 4 } },
    { contrato: ANTERIOR, resumen: { ...RESUMEN, diasProgramados: 60, diasTrabajados: 55, diasFaltados: 5 } },
  ],
};

type Envio = { ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN') {
  const pedidos = { jornadas: [] as URLSearchParams[], programacion: [] as URLSearchParams[], resumen: [] as URLSearchParams[], envios: [] as Envio[] };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/trabajadores/7`, () => HttpResponse.json(LUIS)),
    http.get(`${BASE}/api/v1/trabajadores/7/contratos`, () => HttpResponse.json([contrato(), ANTERIOR])),
    http.get(`${BASE}/api/v1/personal/7/historial-laboral`, () => HttpResponse.json(HISTORIAL)),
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

describe('Contrato y antigüedad en la ficha', () => {
  beforeEach(() => {
    fingirPantalla(true);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-23T15:00:00Z'));
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('muestra desde cuándo es empleado, su contrato vigente con la planilla y cuánto le falta', async () => {
    preparar();
    montar('/personal/trabajadores/7/ficha');
    const seccion = within(await screen.findByRole('region', { name: 'Contrato y antigüedad' }));
    expect(await seccion.findByText('02/03/2026')).toBeInTheDocument();
    expect(seccion.getByText('267 días')).toBeInTheDocument();
    expect(seccion.getByText('Plazo fijo')).toBeInTheDocument();
    expect(seccion.getByText('En planilla')).toBeInTheDocument();
    expect(seccion.getByText('Operador de playa')).toBeInTheDocument();
    expect(seccion.getByText('Del 01/06/2026 al 10/12/2026 · 6 meses')).toBeInTheDocument();
    expect(seccion.getByText('Vence en 17 días')).toBeInTheDocument();
  });

  it('resume lo trabajado y faltado desde su ingreso y contrato por contrato', async () => {
    preparar();
    montar('/personal/trabajadores/7/ficha');
    const desde = within(await screen.findByRole('region', { name: /Desde su ingreso/ }));
    expect(await desde.findByText('201 de 210 trabajados')).toBeInTheDocument();
    expect(desde.getByText('9 faltas')).toBeInTheDocument();
    const tabla = within(await screen.findByRole('table', { name: 'Contratos' }));
    const filas = tabla.getAllByRole('row');
    expect(filas).toHaveLength(3);
    expect(within(filas[1]!).getByText('Plazo fijo')).toBeInTheDocument();
    expect(within(filas[1]!).getByText('146 de 150')).toBeInTheDocument();
    expect(within(filas[2]!).getByText('Prácticas')).toBeInTheDocument();
    expect(within(filas[2]!).getByText('Convenio de prácticas')).toBeInTheDocument();
    expect(within(filas[2]!).getByText('Vencido')).toBeInTheDocument();
    expect(within(filas[2]!).getByText('5')).toBeInTheDocument();
  });

  it('sin contrato vigente lo dice', async () => {
    preparar();
    servidor.use(
      http.get(`${BASE}/api/v1/personal/7/historial-laboral`, () =>
        HttpResponse.json({ ...HISTORIAL, contratoVigente: null, porContrato: [] })),
      http.get(`${BASE}/api/v1/trabajadores/7/contratos`, () => HttpResponse.json([])),
    );
    montar('/personal/trabajadores/7/ficha');
    const seccion = within(await screen.findByRole('region', { name: 'Contrato y antigüedad' }));
    expect(await seccion.findByText('Sin contrato vigente')).toBeInTheDocument();
    expect(await screen.findByText('Sin contratos registrados.')).toBeInTheDocument();
  });

  it('registra un contrato: el plazo indeterminado no pide fecha de fin y la planilla se deduce del tipo', async () => {
    const pedidos = preparar();
    servidor.use(
      http.post(`${BASE}/api/v1/trabajadores/7/contratos`, async ({ request }) => {
        pedidos.envios.push({ ruta: 'contrato', cuerpo: await request.json() });
        return HttpResponse.json(contrato({ id: 42, tipo: 'INDETERMINADO', fechaFin: null }), { status: 201 });
      }),
    );
    montar('/personal/trabajadores/7/ficha');
    const usuaria = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await usuaria.click(await screen.findByRole('button', { name: 'Registrar contrato' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Registrar contrato' }));
    await usuaria.selectOptions(dialogo.getByLabelText('Tipo de contrato'), 'LOCACION_SERVICIOS');
    expect(dialogo.getByText('Planilla: no, recibo por honorarios')).toBeInTheDocument();
    expect(dialogo.getByLabelText('Fecha de fin')).toBeRequired();
    await usuaria.selectOptions(dialogo.getByLabelText('Tipo de contrato'), 'INDETERMINADO');
    expect(dialogo.getByText('Planilla: sí, en planilla')).toBeInTheDocument();
    expect(dialogo.queryByLabelText('Fecha de fin')).not.toBeInTheDocument();
    await usuaria.type(dialogo.getByLabelText('Cargo'), 'Jefe de playa');
    fireEvent.change(dialogo.getByLabelText('Fecha de inicio'), { target: { value: '2026-12-11' } });
    await usuaria.click(dialogo.getByRole('button', { name: 'Registrar' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(1));
    expect(pedidos.envios[0]!.cuerpo).toEqual({ tipo: 'INDETERMINADO', cargo: 'Jefe de playa', fechaInicio: '2026-12-11' });
    expect(await screen.findByText('Contrato registrado.')).toBeInTheDocument();
  });

  it('el mensaje de la API se ve si el contrato se cruza con otro', async () => {
    preparar();
    servidor.use(
      http.post(`${BASE}/api/v1/trabajadores/7/contratos`, () =>
        HttpResponse.json({ title: 'Conflicto', detail: 'Se cruza con el contrato del 01/06/2026 al 10/12/2026' }, { status: 409 })),
    );
    montar('/personal/trabajadores/7/ficha');
    const usuaria = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await usuaria.click(await screen.findByRole('button', { name: 'Registrar contrato' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Registrar contrato' }));
    await usuaria.type(dialogo.getByLabelText('Cargo'), 'Operador');
    fireEvent.change(dialogo.getByLabelText('Fecha de inicio'), { target: { value: '2026-07-01' } });
    fireEvent.change(dialogo.getByLabelText('Fecha de fin'), { target: { value: '2026-12-31' } });
    await usuaria.click(dialogo.getByRole('button', { name: 'Registrar' }));
    expect(await dialogo.findByText('Se cruza con el contrato del 01/06/2026 al 10/12/2026')).toBeInTheDocument();
  });

  it('termina el contrato vigente con su fecha y motivo', async () => {
    const pedidos = preparar();
    servidor.use(
      http.post(`${BASE}/api/v1/trabajadores/7/contratos/41/termino`, async ({ request }) => {
        pedidos.envios.push({ ruta: 'termino', cuerpo: await request.json() });
        return HttpResponse.json(contrato({ termino: '2026-11-30', motivoTermino: 'Renuncia', finEfectivo: '2026-11-30' }));
      }),
    );
    montar('/personal/trabajadores/7/ficha');
    const usuaria = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await usuaria.click(await screen.findByRole('button', { name: 'Terminar el contrato del 01/06/2026' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Terminar contrato' }));
    fireEvent.change(dialogo.getByLabelText('Último día'), { target: { value: '2026-11-30' } });
    await usuaria.type(dialogo.getByLabelText('Motivo'), 'Renuncia');
    await usuaria.click(dialogo.getByRole('button', { name: 'Terminar' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(1));
    expect(pedidos.envios[0]!.cuerpo).toEqual({ fecha: '2026-11-30', motivo: 'Renuncia' });
    expect(screen.queryByRole('button', { name: 'Terminar el contrato del 03/03/2026' })).not.toBeInTheDocument();
  });
});

describe('Detalles del contrato en la ficha', () => {
  beforeEach(() => {
    fingirPantalla(true);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-23T15:00:00Z'));
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('el último día dice «Vence hoy», un contrato corto dice sus días y uno terminado dice lo pactado', async () => {
    preparar();
    const terminado = contrato({ id: 39, fechaInicio: '2025-06-01', fechaFin: '2025-11-30', termino: '2025-07-15', finEfectivo: '2025-07-15', estado: 'TERMINADO', vencePronto: false, venceEnDias: null });
    const corto = contrato({ id: 38, tipo: 'LOCACION_SERVICIOS', planilla: 'RECIBO_HONORARIOS', fechaInicio: '2025-05-01', fechaFin: '2025-05-15', finEfectivo: '2025-05-15', duracionMeses: 0, duracionDias: 15, estado: 'VENCIDO', vencePronto: false, venceEnDias: null });
    servidor.use(
      http.get(`${BASE}/api/v1/personal/7/historial-laboral`, () =>
        HttpResponse.json({ ...HISTORIAL, contratoVigente: contrato({ venceEnDias: 0 }) })),
      http.get(`${BASE}/api/v1/trabajadores/7/contratos`, () => HttpResponse.json([contrato({ venceEnDias: 0 }), terminado, corto])),
    );
    montar('/personal/trabajadores/7/ficha');
    const seccion = within(await screen.findByRole('region', { name: 'Contrato y antigüedad' }));
    expect(await seccion.findByText('Vence hoy')).toBeInTheDocument();
    const tabla = within(await screen.findByRole('table', { name: 'Contratos' }));
    expect(tabla.getByText('Del 01/06/2025 al 15/07/2025 · terminado (pactado hasta el 30/11/2025)')).toBeInTheDocument();
    expect(tabla.getByText('Del 01/05/2025 al 15/05/2025 · 15 días')).toBeInTheDocument();
  });

  it('informa los días antes del primer contrato y los huecos entre contratos', async () => {
    preparar();
    servidor.use(
      http.get(`${BASE}/api/v1/personal/7/historial-laboral`, () =>
        HttpResponse.json({
          ...HISTORIAL,
          antesDelPrimerContrato: { desde: '2024-01-02', hasta: '2026-03-01', dias: 790 },
          huecos: [{ desde: '2026-06-01', hasta: '2026-06-30', dias: 30 }],
        })),
    );
    montar('/personal/trabajadores/7/ficha');
    expect(await screen.findByText('Incluye 790 días desde su ingreso hasta su primer contrato registrado.')).toBeInTheDocument();
    expect(screen.getByText('Sin contrato del 01/06/2026 al 30/06/2026 (30 días): no se cuentan.')).toBeInTheDocument();
  });

  it('anula un contrato mal registrado con su motivo', async () => {
    const pedidos = preparar();
    servidor.use(
      http.post(`${BASE}/api/v1/trabajadores/7/contratos/40/anulacion`, async ({ request }) => {
        pedidos.envios.push({ ruta: 'anulacion', cuerpo: await request.json() });
        return HttpResponse.json({ ...ANTERIOR, estado: 'ANULADO', motivoAnulacion: 'Tipo equivocado' });
      }),
    );
    montar('/personal/trabajadores/7/ficha');
    const usuaria = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await usuaria.click(await screen.findByRole('button', { name: 'Anular el contrato del 02/03/2026' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Anular contrato' }));
    await usuaria.type(dialogo.getByLabelText('Motivo'), 'Tipo equivocado');
    await usuaria.click(dialogo.getByRole('button', { name: 'Anular' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(1));
    expect(pedidos.envios[0]!.cuerpo).toEqual({ motivo: 'Tipo equivocado' });
    expect(await screen.findByText('Contrato anulado.')).toBeInTheDocument();
  });

  it('la locación de servicios avisa que no lleva horario ni asistencia', async () => {
    preparar();
    montar('/personal/trabajadores/7/ficha');
    const usuaria = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    await usuaria.click(await screen.findByRole('button', { name: 'Registrar contrato' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Registrar contrato' }));
    expect(dialogo.queryByRole('note')).not.toBeInTheDocument();
    await usuaria.selectOptions(dialogo.getByLabelText('Tipo de contrato'), 'LOCACION_SERVICIOS');
    expect(dialogo.getByRole('note')).toHaveTextContent('no lleva horario, turnos ni control de asistencia');
    fireEvent.change(dialogo.getByLabelText('Fecha de inicio'), { target: { value: '2026-12-01' } });
    expect(dialogo.getByLabelText('Fecha de fin')).toHaveAttribute('min', '2026-12-01');
  });
});
