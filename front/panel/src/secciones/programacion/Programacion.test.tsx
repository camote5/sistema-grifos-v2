import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { delay, http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const TURNOS = [
  { id: 1, nombre: 'Mañana', horaInicio: '06:00:00', horaFin: '14:00:00' },
  { id: 2, nombre: 'Tarde', horaInicio: '14:00:00', horaFin: '22:00:00' },
  { id: 3, nombre: 'Noche', horaInicio: '22:00:00', horaFin: '06:00:00' },
];

const NOMBRE_DE = new Map([[1, 'Mañana'], [2, 'Tarde'], [3, 'Noche']]);

type Mapa = Record<string, number | undefined>;

/** La semana del lunes dado: cada día con el turno de `turnos[fecha]` y `trabajados` ya trabajados. */
function semana(lunes: string, turnos: Mapa, trabajados: string[] = []) {
  const base = new Date(`${lunes}T00:00:00Z`);
  return Array.from({ length: 7 }, (_, i) => {
    const fecha = new Date(base.getTime() + i * 86_400_000).toISOString().slice(0, 10);
    const turnoId = turnos[fecha];
    return {
      fecha,
      ...(turnoId !== undefined && { turnoId, turno: NOMBRE_DE.get(turnoId) }),
      trabajada: trabajados.includes(fecha),
    };
  });
}

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

type Personal = { trabajadores: Array<Record<string, unknown>>; usuarios: Array<Record<string, unknown>> };

// Luis (7) y Rosa (10) ya están en la cuadrícula, con su cuenta de operador activa.
const PERSONAL_BASE: Personal = {
  trabajadores: [
    { id: 7, dni: '40111222', nombreCompleto: 'Luis Pérez', activo: true, username: 'lperez' },
    { id: 10, dni: '40777888', nombreCompleto: 'Rosa Díaz', activo: true, username: 'rdiaz' },
  ],
  usuarios: [
    { id: 20, username: 'lperez', rol: 'OPERADOR', activo: true, trabajadorId: 7 },
    { id: 21, username: 'rdiaz', rol: 'OPERADOR', activo: true, trabajadorId: 10 },
  ],
};

function preparar(rol = 'ADMIN', personal: Personal = PERSONAL_BASE) {
  const pedidos = { semanas: [] as URLSearchParams[], envios: [] as Envio[] };
  const datos = {
    luis: { '2026-11-23': 1, '2026-11-24': 1, '2026-11-25': 2 } as Mapa,
    rosa: {} as Mapa,
  };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/trabajadores`, () => HttpResponse.json(personal.trabajadores)),
    http.get(`${BASE}/api/v1/usuarios`, () => HttpResponse.json(personal.usuarios)),
    http.get(`${BASE}/api/v1/programacion/turnos`, () => HttpResponse.json(TURNOS)),
    http.get(`${BASE}/api/v1/programacion`, ({ request }) => {
      const p = new URL(request.url).searchParams;
      pedidos.semanas.push(p);
      const lunes = p.get('desde')!;
      return HttpResponse.json([
        { trabajadorId: 7, nombre: 'Luis Pérez', dias: semana(lunes, datos.luis, ['2026-11-23']) },
        { trabajadorId: 10, nombre: 'Rosa Díaz', dias: semana(lunes, datos.rosa) },
      ]);
    }),
  );
  return { pedidos, datos };
}

function aceptar(pedidos: { envios: Envio[] }, metodo: 'put' | 'post', ruta: string, respuesta: (cuerpo: unknown) => Response) {
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      const cuerpo = await request.json().catch(() => null);
      pedidos.envios.push({ metodo: metodo.toUpperCase(), ruta, cuerpo });
      return respuesta(cuerpo);
    }),
  );
}

const celda = (nombre: string, fecha: string) => screen.findByRole('combobox', { name: `${nombre}, ${fecha}` });

describe('Programación', () => {
  beforeEach(() => {
    fingirPantalla(true);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-23T15:00:00Z'));
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('muestra la semana de lunes a domingo con un select de turno por celda y navegación entre semanas', async () => {
    const { pedidos } = preparar();
    montar('/programacion');
    expect(await screen.findByText(/Semana del 23\/11\/2026 al 29\/11\/2026/)).toBeInTheDocument();
    const tabla = within(await screen.findByRole('table', { name: 'Programación semanal' }));
    expect(tabla.getAllByRole('columnheader').map((c) => c.textContent)).toEqual([
      'Trabajador', 'lun 23/11', 'mar 24/11', 'mié 25/11', 'jue 26/11', 'vie 27/11', 'sáb 28/11', 'dom 29/11',
    ]);
    expect(pedidos.semanas[0]!.get('desde')).toBe('2026-11-23');
    expect(pedidos.semanas[0]!.get('hasta')).toBe('2026-11-29');
    expect(tabla.getByRole('link', { name: 'Luis Pérez' })).toHaveAttribute('href', '/personal/trabajadores/7/ficha');

    const martes = await celda('Luis Pérez', '24/11/2026');
    expect(martes).toHaveValue('1');
    expect(within(martes).getAllByRole('option').map((o) => o.textContent)).toEqual(['Descanso', 'Mañana 06:00–14:00', 'Tarde 14:00–22:00', 'Noche 22:00–06:00']);
    expect(await celda('Luis Pérez', '25/11/2026')).toHaveValue('2');
    expect(await celda('Rosa Díaz', '24/11/2026')).toHaveValue('');
    // Un día ya trabajado no se cambia: sin select, con su pastilla.
    expect(screen.queryByRole('combobox', { name: 'Luis Pérez, 23/11/2026' })).not.toBeInTheDocument();
    expect(tabla.getByText('Ya trabajado')).toBeInTheDocument();

    expect(screen.getByRole('link', { name: '‹ Semana anterior' })).toHaveAttribute('href', '/programacion?semana=2026-11-16');
    expect(screen.getByRole('link', { name: 'Semana siguiente ›' })).toHaveAttribute('href', '/programacion?semana=2026-11-30');
  });

  it('una fecha de la URL cae en el lunes de su semana', async () => {
    const { pedidos } = preparar();
    montar('/programacion?semana=2026-11-26');
    await screen.findByText(/Semana del 23\/11\/2026 al 29\/11\/2026/);
    await waitFor(() => expect(pedidos.semanas).toHaveLength(1));
    expect(pedidos.semanas[0]!.get('desde')).toBe('2026-11-23');
  });

  it('cambiar dos celdas y guardar envía solo esos dos cambios (la API cambia una celda por PUT)', async () => {
    const { pedidos, datos } = preparar();
    aceptar(pedidos, 'put', '/programacion', () => new HttpResponse(null, { status: 200 }));
    montar('/programacion');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await celda('Luis Pérez', '24/11/2026'), '3');
    await usuario.selectOptions(await celda('Rosa Díaz', '26/11/2026'), '2');
    // Volver a elegir lo que ya había no es un cambio.
    await usuario.selectOptions(await celda('Luis Pérez', '25/11/2026'), '1');
    await usuario.selectOptions(await celda('Luis Pérez', '25/11/2026'), '2');
    const antes = pedidos.semanas.length;
    datos.luis['2026-11-24'] = 3;
    datos.rosa['2026-11-26'] = 2;
    await usuario.click(screen.getByRole('button', { name: 'Guardar programación' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(2));
    expect(pedidos.envios).toEqual([
      { metodo: 'PUT', ruta: '/programacion', cuerpo: { trabajadorId: 7, fecha: '2026-11-24', turnoId: 3 } },
      { metodo: 'PUT', ruta: '/programacion', cuerpo: { trabajadorId: 10, fecha: '2026-11-26', turnoId: 2 } },
    ]);
    expect(await screen.findByText('Programación guardada (2 días).')).toBeInTheDocument();
    await waitFor(() => expect(pedidos.semanas.length).toBeGreaterThan(antes));
  });

  it('pasar a descanso no manda turno y el motivo viaja en cada cambio', async () => {
    const { pedidos } = preparar();
    aceptar(pedidos, 'put', '/programacion', () => new HttpResponse(null, { status: 200 }));
    montar('/programacion');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await celda('Luis Pérez', '24/11/2026'), '');
    await usuario.type(screen.getByLabelText(/^Motivo/), '  Descanso médico con certificado ');
    await usuario.click(screen.getByRole('button', { name: 'Guardar programación' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(1));
    expect(pedidos.envios[0]!.cuerpo).toEqual({ trabajadorId: 7, fecha: '2026-11-24', motivo: 'Descanso médico con certificado' });
    // Guardado todo, el motivo no se arrastra al siguiente cambio.
    await screen.findByText('Programación guardada (1 día).');
    expect(screen.getByLabelText(/^Motivo/)).toHaveValue('');
  });

  it('con tres cambios y el 2.º rechazado se mandan los tres, solo la celda fallida sigue elegida y conserva el motivo; el siguiente «Guardar» reenvía solo esa', async () => {
    const { pedidos, datos } = preparar();
    let fallar = true;
    aceptar(pedidos, 'put', '/programacion', (cuerpo) => {
      const c = cuerpo as { fecha: string; trabajadorId: number };
      if (fallar && c.trabajadorId === 10 && c.fecha === '2026-11-26') {
        return HttpResponse.json({ title: 'Operación no permitida', status: 422, detail: 'Día pasado: escribe el motivo' }, { status: 422 });
      }
      if (c.trabajadorId === 7) datos.luis[c.fecha] = 3;
      return new HttpResponse(null, { status: 200 });
    });
    montar('/programacion');
    const usuario = userEvent.setup();
    await usuario.selectOptions(await celda('Luis Pérez', '24/11/2026'), '3');
    await usuario.selectOptions(await celda('Rosa Díaz', '26/11/2026'), '2');
    await usuario.selectOptions(await celda('Luis Pérez', '27/11/2026'), '3');
    await usuario.type(screen.getByLabelText(/^Motivo/), 'Reprogramación');
    await usuario.click(screen.getByRole('button', { name: 'Guardar programación' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(3));
    expect(await screen.findByText('Programación guardada (2 días).')).toBeInTheDocument();
    expect(await screen.findByText('Rosa Díaz, 26/11/2026: Día pasado: escribe el motivo')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Rosa Díaz, 26/11/2026' })).toHaveValue('2'));
    expect(screen.getByLabelText(/^Motivo/)).toHaveValue('Reprogramación');

    fallar = false;
    await usuario.click(screen.getByRole('button', { name: 'Guardar programación' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(4));
    expect(pedidos.envios[3]!.cuerpo).toEqual({ trabajadorId: 10, fecha: '2026-11-26', turnoId: 2, motivo: 'Reprogramación' });
  });

  it('mientras se guarda los selects y el motivo están deshabilitados', async () => {
    const { pedidos } = preparar();
    servidor.use(
      http.put(`${BASE}/api/v1/programacion`, async () => {
        await delay(150);
        return new HttpResponse(null, { status: 200 });
      }),
    );
    montar('/programacion');
    const usuario = userEvent.setup();
    const martes = await celda('Luis Pérez', '24/11/2026');
    await usuario.selectOptions(martes, '2');
    await usuario.click(screen.getByRole('button', { name: 'Guardar programación' }));
    await waitFor(() => expect(martes).toBeDisabled());
    expect(screen.getByLabelText(/^Motivo/)).toBeDisabled();
    await waitFor(() => expect(martes).toBeEnabled());
    expect(pedidos.envios).toEqual([]);
  });

  it('un turno sin horas no muestra «undefined»', async () => {
    preparar();
    servidor.use(http.get(`${BASE}/api/v1/programacion/turnos`, () => HttpResponse.json([{ id: 1, nombre: 'Mañana' }])));
    montar('/programacion');
    const martes = await celda('Luis Pérez', '24/11/2026');
    expect(within(martes).getAllByRole('option').map((o) => o.textContent)).toEqual(['Descanso', 'Mañana']);
  });

  it('sin cambios avisa y no envía nada', async () => {
    const { pedidos } = preparar();
    montar('/programacion');
    await celda('Luis Pérez', '24/11/2026');
    await userEvent.setup().click(screen.getByRole('button', { name: 'Guardar programación' }));
    expect(await screen.findByText('No había cambios que guardar.')).toBeInTheDocument();
    expect(pedidos.envios).toEqual([]);
  });

  it('cambiar un día pasado sin motivo muestra el mensaje de la API y conserva lo elegido', async () => {
    const { pedidos } = preparar();
    aceptar(pedidos, 'put', '/programacion', () =>
      HttpResponse.json(
        { title: 'Operación no permitida', status: 422, detail: 'Para cambiar la programación de un día pasado (2026-11-24) escribe el motivo, por ejemplo un descanso médico' },
        { status: 422 },
      ),
    );
    montar('/programacion');
    const usuario = userEvent.setup();
    const martes = await celda('Luis Pérez', '24/11/2026');
    await usuario.selectOptions(martes, '2');
    await usuario.click(screen.getByRole('button', { name: 'Guardar programación' }));
    expect(
      await screen.findByText('Luis Pérez, 24/11/2026: Para cambiar la programación de un día pasado (2026-11-24) escribe el motivo, por ejemplo un descanso médico'),
    ).toBeInTheDocument();
    expect(martes).toHaveValue('2');
  });

  it('copiar la semana anterior pide confirmación; cancelar no envía y confirmar copia y vuelve a pedir la semana', async () => {
    const { pedidos } = preparar();
    aceptar(pedidos, 'post', '/programacion/copiar-semana', () => HttpResponse.json([]));
    montar('/programacion');
    const usuario = userEvent.setup();
    await celda('Luis Pérez', '24/11/2026');
    await usuario.click(screen.getByRole('button', { name: 'Copiar semana anterior' }));
    const dialogo = within(await screen.findByRole('dialog', { name: 'Copiar la semana anterior' }));
    expect(dialogo.getByText(/del 16\/11\/2026 al 22\/11\/2026/)).toBeInTheDocument();
    await usuario.click(dialogo.getByRole('button', { name: 'Cancelar' }));
    expect(pedidos.envios).toEqual([]);

    const antes = pedidos.semanas.length;
    await usuario.click(screen.getByRole('button', { name: 'Copiar semana anterior' }));
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Copiar la semana anterior' })).getByRole('button', { name: 'Sí, copiar' }));
    await waitFor(() => expect(pedidos.envios).toHaveLength(1));
    expect(pedidos.envios[0]).toEqual({ metodo: 'POST', ruta: '/programacion/copiar-semana', cuerpo: { desde: '2026-11-23' } });
    expect(await screen.findByText('Se copió la semana anterior (los días ya trabajados o pasados no cambian).')).toBeInTheDocument();
    await waitFor(() => expect(pedidos.semanas.length).toBeGreaterThan(antes));
  });

  it('al copiar, la semana nueva de la respuesta se ve sin esperar a la nueva consulta', async () => {
    const { pedidos } = preparar();
    montar('/programacion');
    const usuario = userEvent.setup();
    expect(await celda('Luis Pérez', '24/11/2026')).toHaveValue('1');
    servidor.use(
      http.post(`${BASE}/api/v1/programacion/copiar-semana`, () =>
        HttpResponse.json([{ trabajadorId: 7, nombre: 'Luis Pérez', dias: semana('2026-11-23', { '2026-11-24': 3 }) }, { trabajadorId: 10, nombre: 'Rosa Díaz', dias: semana('2026-11-23', {}) }]),
      ),
      http.get(`${BASE}/api/v1/programacion`, async () => {
        await delay(400);
        return HttpResponse.json([]);
      }),
    );
    await usuario.click(screen.getByRole('button', { name: 'Copiar semana anterior' }));
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Copiar la semana anterior' })).getByRole('button', { name: 'Sí, copiar' }));
    await waitFor(() => expect(screen.getByRole('combobox', { name: 'Luis Pérez, 24/11/2026' })).toHaveValue('3'), { timeout: 300 });
    expect(pedidos.envios).toEqual([]);
  });

  it('si la API rechaza la copia muestra su motivo dentro del diálogo', async () => {
    const { pedidos } = preparar();
    aceptar(pedidos, 'post', '/programacion/copiar-semana', () =>
      HttpResponse.json({ title: 'Operación no permitida', status: 422, detail: 'La semana se copia desde un lunes' }, { status: 422 }),
    );
    montar('/programacion');
    const usuario = userEvent.setup();
    await celda('Luis Pérez', '24/11/2026');
    await usuario.click(screen.getByRole('button', { name: 'Copiar semana anterior' }));
    await usuario.click(within(await screen.findByRole('dialog', { name: 'Copiar la semana anterior' })).getByRole('button', { name: 'Sí, copiar' }));
    expect(await screen.findByText('La semana se copia desde un lunes')).toBeInTheDocument();
  });

  it('el DUENO no ve la programación ni se piden datos', async () => {
    const { pedidos } = preparar('DUENO');
    montar('/programacion');
    expect(await screen.findByText('Solo el administrador puede programar los turnos.')).toBeInTheDocument();
    expect(pedidos.semanas).toEqual([]);
    expect(screen.queryByRole('button', { name: 'Guardar programación' })).not.toBeInTheDocument();
  });
  describe('personal sin horario', () => {
    const VOLVER = encodeURIComponent('/programacion?semana=2026-11-23');
    const personal = (extra: Personal): Personal => ({
      trabajadores: [...PERSONAL_BASE.trabajadores, ...extra.trabajadores],
      usuarios: [...PERSONAL_BASE.usuarios, ...extra.usuarios],
    });

    it('un trabajador sin cuenta aparece con «Crear cuenta de operador» hacia el formulario con trabajador y volver', async () => {
      preparar('ADMIN', personal({ trabajadores: [{ id: 30, dni: '40999000', nombreCompleto: 'Ana Soto', activo: true }], usuarios: [] }));
      montar('/programacion');
      const tarjeta = within(await screen.findByRole('region', { name: 'Personal sin horario' }));
      expect(tarjeta.getByText('Ana Soto')).toBeInTheDocument();
      expect(tarjeta.getByText('Sin cuenta de operador')).toBeInTheDocument();
      expect(tarjeta.getByRole('link', { name: 'Crear cuenta de operador' })).toHaveAttribute(
        'href',
        `/personal/cuentas/nueva?trabajador=30&volver=${VOLVER}`,
      );
      expect(tarjeta.queryByText('Luis Pérez')).not.toBeInTheDocument();
      expect(tarjeta.queryByText('Rosa Díaz')).not.toBeInTheDocument();
    });

    it('cuenta de operador desactivada: «Activar cuenta»; cuenta de otro rol: motivo sin acción', async () => {
      preparar(
        'ADMIN',
        personal({
          trabajadores: [
            { id: 31, dni: '40000031', nombreCompleto: 'Beto Vega', activo: true },
            { id: 32, dni: '40000032', nombreCompleto: 'Carla Ruiz', activo: true },
            { id: 33, dni: '40000033', nombreCompleto: 'Dino Baja', activo: false },
          ],
          usuarios: [
            { id: 41, username: 'bvega', rol: 'OPERADOR', activo: false, trabajadorId: 31 },
            { id: 42, username: 'cruiz', rol: 'DUENO', activo: true, trabajadorId: 32 },
          ],
        }),
      );
      montar('/programacion');
      const tarjeta = within(await screen.findByRole('region', { name: 'Personal sin horario' }));
      expect(await tarjeta.findByText('Su cuenta de operador está desactivada')).toBeInTheDocument();
      expect(tarjeta.getByRole('link', { name: 'Activar cuenta' })).toHaveAttribute('href', `/personal/cuentas/41?volver=${VOLVER}`);
      expect(tarjeta.getByText('Su cuenta es de Dueño: no marca horas en la terminal')).toBeInTheDocument();
      expect(tarjeta.getAllByRole('link')).toHaveLength(1);
      // Un trabajador de baja no se programa: no aparece.
      expect(tarjeta.queryByText('Dino Baja')).not.toBeInTheDocument();
    });

    it('una cuenta de operador activa sin trabajador pide «Vincular trabajador»', async () => {
      preparar('ADMIN', personal({ trabajadores: [], usuarios: [{ id: 50, username: 'demo.cajero', rol: 'OPERADOR', activo: true }] }));
      montar('/programacion');
      const tarjeta = within(await screen.findByRole('region', { name: 'Cuentas de operador sin trabajador' }));
      expect(tarjeta.getByText('demo.cajero')).toBeInTheDocument();
      expect(tarjeta.getByText('Sin trabajador vinculado')).toBeInTheDocument();
      expect(tarjeta.getByRole('link', { name: 'Vincular trabajador' })).toHaveAttribute('href', `/personal/cuentas/50?volver=${VOLVER}`);
    });

    it('sin nadie que falte no hay tarjetas y la cabecera trae «Agregar trabajador» con volver', async () => {
      preparar();
      montar('/programacion');
      await celda('Luis Pérez', '24/11/2026');
      expect(screen.queryByRole('region', { name: 'Personal sin horario' })).not.toBeInTheDocument();
      expect(screen.queryByRole('region', { name: 'Cuentas de operador sin trabajador' })).not.toBeInTheDocument();
      expect(screen.getByRole('link', { name: 'Agregar trabajador' })).toHaveAttribute('href', `/personal/trabajadores/nuevo?volver=${VOLVER}`);
      expect(screen.getByText(/Se programa a quien tiene una cuenta de operador activa/)).toBeInTheDocument();
    });

    it('con la cuadrícula vacía explica por qué y remite a «Personal sin horario»', async () => {
      preparar('ADMIN', { trabajadores: [{ id: 30, dni: '40999000', nombreCompleto: 'Ana Soto', activo: true }], usuarios: [] });
      servidor.use(http.get(`${BASE}/api/v1/programacion`, () => HttpResponse.json([])));
      montar('/programacion');
      expect(await screen.findByText(/Ninguna persona tiene horario esta semana/)).toHaveTextContent('Personal sin horario');
      expect(await screen.findByRole('link', { name: 'Crear cuenta de operador' })).toBeInTheDocument();
    });
  });
});
