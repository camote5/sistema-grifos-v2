import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const TRABAJADORES = [
  { id: 7, dni: '40111222', nombres: 'Luis', apellidos: 'Pérez', nombreCompleto: 'Luis Pérez', telefono: '987654321', fechaIngreso: '2026-03-02', activo: true, usuarioId: 20, username: 'lperez' },
  { id: 8, dni: '40333444', nombres: 'Rosa', apellidos: 'Díaz', nombreCompleto: 'Rosa Díaz', fechaIngreso: '2026-04-10', activo: false },
  { id: 9, dni: '40555666', nombres: 'Ana', apellidos: 'Quispe', nombreCompleto: 'Ana Quispe', fechaIngreso: '2026-01-05', activo: true, usuarioId: 1, username: 'ana' },
];

const CUENTAS = [
  { id: 20, username: 'lperez', email: 'luis@grifo.pe', rol: 'OPERADOR', activo: true, trabajadorId: 7, trabajador: 'Luis Pérez', tienePin: true, sesion: { terminalCodigo: 'T-01', desde: '2026-11-23T11:05:00Z' } },
  { id: 1, username: 'ana', rol: 'ADMIN', activo: true, trabajadorId: 9, trabajador: 'Ana Quispe', tienePin: false },
  { id: 21, username: 'duenio', rol: 'DUENO', activo: false },
];

function fila(trabajadorId: number, sobrescribir: Record<string, unknown> = {}) {
  return {
    trabajadorId,
    nombre: 'Luis Pérez',
    dni: '40111222',
    usuario: 'lperez',
    diasProgramados: 10,
    diasTrabajados: 9,
    diasFaltados: 1,
    minutosProgramados: 4800,
    minutosTrabajados: 4332,
    minutosExtra: 30,
    minutosFalta: 480,
    minutosTardanza: 20,
    tardanzas: 2,
    promedioMinutosPorDia: 481,
    calificacion: 'CON_OBSERVACIONES',
    ...sobrescribir,
  };
}

/** Hoy es lunes 23/11/2026 (quincena del 16 al 30). */
function preparar(rol = 'ADMIN') {
  const pedidos = { trabajadores: [] as URLSearchParams[], usuarios: 0, resumen: [] as Array<[string | null, string | null]> };
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/trabajadores`, ({ request }) => {
      pedidos.trabajadores.push(new URL(request.url).searchParams);
      return HttpResponse.json(TRABAJADORES);
    }),
    http.get(`${BASE}/api/v1/usuarios`, () => {
      pedidos.usuarios += 1;
      return HttpResponse.json(CUENTAS);
    }),
    http.get(`${BASE}/api/v1/personal/resumen`, ({ request }) => {
      const { searchParams: p } = new URL(request.url);
      pedidos.resumen.push([p.get('desde'), p.get('hasta')]);
      const hoy = p.get('desde') === p.get('hasta');
      return HttpResponse.json(hoy ? [fila(7, { diasFaltados: 0, diasTrabajados: 1, diasProgramados: 1 })] : [fila(7)]);
    }),
  );
  return pedidos;
}

describe('Personal', () => {
  beforeEach(() => {
    fingirPantalla(true);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-23T15:00:00Z'));
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('el ADMIN ve trabajadores con estado de hoy y calificación de la quincena, y las cuentas de acceso', async () => {
    const pedidos = preparar();
    montar('/personal');
    const luis = (await screen.findByRole('rowheader', { name: 'Luis Pérez' })).closest('tr')!;
    expect(within(luis).getByRole('link', { name: 'Luis Pérez' })).toHaveAttribute('href', '/personal/trabajadores/7/ficha');
    expect(within(luis).getByText('40111222')).toBeInTheDocument();
    expect(within(luis).getByText('987654321')).toBeInTheDocument();
    expect(within(luis).getByText('02/03/2026')).toBeInTheDocument();
    expect(within(luis).getByText('lperez')).toBeInTheDocument();
    expect(await within(luis).findByText('Con jornada')).toBeInTheDocument();
    expect(await within(luis).findByText('Con observaciones')).toBeInTheDocument();
    expect(within(luis).getByText('72 h 12 min · 1 faltas · 2 tardanzas')).toBeInTheDocument();
    expect(within(luis).getByRole('link', { name: 'Editar Luis Pérez' })).toHaveAttribute('href', '/personal/trabajadores/7');

    const rosa = screen.getByRole('rowheader', { name: 'Rosa Díaz' }).closest('tr')!;
    expect(within(rosa).getByText('De baja')).toBeInTheDocument();
    expect(within(rosa).getByText('Sin control de horas')).toBeInTheDocument();
    const ana = screen.getByRole('rowheader', { name: 'Ana Quispe' }).closest('tr')!;
    expect(within(ana).getByText('Administrativo · sin control de horas')).toBeInTheDocument();

    const cuentas = within(screen.getByRole('table', { name: 'Cuentas de acceso' }));
    const cuenta = cuentas.getByRole('rowheader', { name: /lperez/ }).closest('tr')!;
    expect(within(cuenta).getByText('luis@grifo.pe')).toBeInTheDocument();
    expect(within(cuenta).getByText('Operador')).toBeInTheDocument();
    expect(within(cuenta).getByText('Terminal T-01 desde 23/11/2026 06:05')).toBeInTheDocument();
    expect(within(cuenta).getByRole('link', { name: 'Editar la cuenta lperez' })).toHaveAttribute('href', '/personal/cuentas/20');
    expect(cuentas.getByText('Desactivada')).toBeInTheDocument();

    // Los botones de la página (el menú tiene sus propios enlaces con los mismos nombres).
    const pagina = within(screen.getByRole('main'));
    expect(pagina.getByRole('link', { name: 'Programación' })).toHaveAttribute('href', '/programacion');
    expect(pagina.getByRole('link', { name: 'Anomalías' })).toHaveAttribute('href', '/anomalias?desde=2026-11-16&hasta=2026-11-30');
    expect(screen.getByRole('link', { name: 'Nueva cuenta' })).toHaveAttribute('href', '/personal/cuentas/nueva');
    expect(screen.getByRole('link', { name: 'Nuevo trabajador' })).toHaveAttribute('href', '/personal/trabajadores/nuevo');
    expect(screen.getByRole('button', { name: 'CSV de la quincena' })).toBeInTheDocument();
    // Sin fechas en la URL: la quincena actual y, aparte, hoy.
    expect(pedidos.resumen).toEqual(expect.arrayContaining([['2026-11-16', '2026-11-30'], ['2026-11-23', '2026-11-23']]));
    const menu = within(screen.getByRole('navigation', { name: 'Principal' }));
    expect(menu.getByRole('link', { name: 'Personal' })).toHaveAttribute('aria-current', 'page');
    expect(menu.getByRole('link', { name: 'Programación' })).toHaveAttribute('href', '/programacion');
    expect(menu.getByRole('link', { name: 'Anomalías' })).toHaveAttribute('href', '/anomalias');
  });

  it('el DUENO ve la lista sin /usuarios ni horas, sin botones de escritura, sin «Editar» ni ficha', async () => {
    const pedidos = preparar('DUENO');
    montar('/personal');
    await screen.findByRole('rowheader', { name: 'Luis Pérez' });
    for (const nombre of ['Programación', 'Anomalías', 'Nueva cuenta', 'Nuevo trabajador']) {
      expect(screen.queryByRole('link', { name: nombre })).not.toBeInTheDocument();
    }
    expect(screen.queryByRole('button', { name: 'CSV de la quincena' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /^Editar/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Luis Pérez' })).not.toBeInTheDocument();
    expect(screen.queryByRole('table', { name: 'Cuentas de acceso' })).not.toBeInTheDocument();
    expect(screen.queryByRole('columnheader', { name: 'Hoy' })).not.toBeInTheDocument();
    expect(screen.queryByRole('form', { name: 'Período' })).not.toBeInTheDocument();
    expect(pedidos.usuarios).toBe(0);
    expect(pedidos.resumen).toEqual([]);
    // En el menú solo existe «Personal»: Programación y Anomalías son del administrador.
    const menu = screen.getByRole('navigation', { name: 'Principal' });
    expect(within(menu).getByRole('link', { name: 'Personal' })).toBeInTheDocument();
    expect(within(menu).queryByRole('link', { name: 'Programación' })).not.toBeInTheDocument();
    expect(within(menu).queryByRole('link', { name: 'Anomalías' })).not.toBeInTheDocument();
  });

  it('cambiar el período pone ?desde=&hasta= en la URL y vuelve a pedir el resumen', async () => {
    const pedidos = preparar();
    const enrutador = montar('/personal');
    await screen.findByRole('rowheader', { name: 'Luis Pérez' });
    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-01' } });
    fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-10' } });
    await userEvent.setup().click(screen.getByRole('button', { name: 'Ver' }));
    await waitFor(() => expect(enrutador.state.location.search).toBe('?desde=2026-11-01&hasta=2026-11-10'));
    await waitFor(() => expect(pedidos.resumen).toContainEqual(['2026-11-01', '2026-11-10']));
  });

  it('un atajo del período es un enlace con sus fechas', async () => {
    preparar();
    montar('/personal');
    await screen.findByRole('rowheader', { name: 'Luis Pérez' });
    expect(screen.getByRole('link', { name: '1.ª quincena' })).toHaveAttribute('href', '/personal?desde=2026-11-01&hasta=2026-11-15');
    expect(screen.getByRole('link', { name: 'Mes' })).toHaveAttribute('href', '/personal?desde=2026-11-01&hasta=2026-11-30');
    expect(screen.getByRole('link', { name: '2.ª quincena' })).toHaveAttribute('aria-current', 'page');
  });

  it('«Desde» posterior a «Hasta» avisa y no consulta ni cambia la URL', async () => {
    const pedidos = preparar();
    const enrutador = montar('/personal');
    await screen.findByRole('rowheader', { name: 'Luis Pérez' });
    const antes = pedidos.resumen.length;
    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-20' } });
    fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-10' } });
    await userEvent.setup().click(screen.getByRole('button', { name: 'Ver' }));
    expect(await screen.findByText('La fecha «Desde» no puede ser posterior a «Hasta».')).toBeInTheDocument();
    expect(enrutador.state.location.search).toBe('');
    expect(pedidos.resumen).toHaveLength(antes);
  });

  it('una URL con el período al revés muestra el mensaje y no pide el resumen del período', async () => {
    const pedidos = preparar();
    montar('/personal?desde=2026-11-20&hasta=2026-11-10');
    await screen.findByRole('rowheader', { name: 'Luis Pérez' });
    expect(screen.getByText('La fecha «Desde» no puede ser posterior a «Hasta».')).toBeInTheDocument();
    expect(pedidos.resumen).not.toContainEqual(['2026-11-20', '2026-11-10']);
  });

  it('buscar pone ?q= en la URL y pide los trabajadores con q', async () => {
    const pedidos = preparar();
    const enrutador = montar('/personal');
    await screen.findByRole('rowheader', { name: 'Luis Pérez' });
    await userEvent.setup().type(screen.getByLabelText('Buscar por DNI o nombre'), 'Pérez{Enter}');
    await waitFor(() => expect(enrutador.state.location.search).toBe('?q=P%C3%A9rez'));
    await waitFor(() => expect(pedidos.trabajadores.some((p) => p.get('q') === 'Pérez')).toBe(true));
  });

  it('«CSV de la quincena» baja personal-<desde>-a-<hasta>.csv con BOM y las filas del resumen', async () => {
    preparar();
    const guardados: Blob[] = [];
    Object.assign(URL, { createObjectURL: (blob: Blob) => (guardados.push(blob), 'blob:falso'), revokeObjectURL: vi.fn() });
    const nombres: string[] = [];
    const clic = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      nombres.push(this.download);
    });
    montar('/personal');
    const boton = await screen.findByRole('button', { name: 'CSV de la quincena' });
    await waitFor(() => expect(boton).toBeEnabled());
    await userEvent.setup().click(boton);
    await waitFor(() => expect(guardados).toHaveLength(1));
    expect(nombres).toEqual(['personal-2026-11-16-a-2026-11-30.csv']);
    const bytes = new Uint8Array(await guardados[0]!.arrayBuffer());
    expect([...bytes.slice(0, 3)]).toEqual([0xef, 0xbb, 0xbf]);
    const texto = new TextDecoder('utf-8', { ignoreBOM: true }).decode(bytes);
    expect(texto).toContain('Período,2026-11-16,2026-11-30');
    expect(texto).toContain('Luis Pérez,40111222,lperez,10,9,1,4800,4332,30,480,20,2,481,CON_OBSERVACIONES');
    clic.mockRestore();
    Reflect.deleteProperty(URL, 'createObjectURL');
    Reflect.deleteProperty(URL, 'revokeObjectURL');
  });
});

describe('Contrato en la lista de Personal', () => {
  beforeEach(() => {
    fingirPantalla(true);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-23T15:00:00Z'));
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('el dueño ve el contrato de cada uno: su tipo, si vence pronto y quién no tiene contrato', async () => {
    preparar('DUENO');
    servidor.use(
      http.get(`${BASE}/api/v1/trabajadores`, () =>
        HttpResponse.json([
          { ...TRABAJADORES[0], contratoVigente: { id: 41, tipo: 'PLAZO_FIJO', planilla: 'PLANILLA', estado: 'VIGENTE', venceEnDias: 1, vencePronto: true } },
          TRABAJADORES[1],
          { ...TRABAJADORES[2], contratoVigente: { id: 42, tipo: 'INDETERMINADO', planilla: 'PLANILLA', estado: 'VIGENTE', vencePronto: false } },
        ])),
    );
    montar('/personal');
    const tabla = within(await screen.findByRole('table', { name: 'Trabajadores' }));
    const luis = within(tabla.getByRole('rowheader', { name: 'Luis Pérez' }).closest('tr')!);
    expect(luis.getByText('Plazo fijo')).toBeInTheDocument();
    expect(luis.getByText('Vence en 1 día')).toBeInTheDocument();
    const ana = within(tabla.getByRole('rowheader', { name: 'Ana Quispe' }).closest('tr')!);
    expect(ana.getByText('Plazo indeterminado')).toBeInTheDocument();
    expect(ana.queryByText(/Vence/)).not.toBeInTheDocument();
    expect(tabla.queryAllByText('Sin contrato vigente')).toHaveLength(0);   // Rosa está de baja: no se marca
  });

  it('un trabajador activo sin contrato se marca', async () => {
    preparar();
    montar('/personal');
    const tabla = within(await screen.findByRole('table', { name: 'Trabajadores' }));
    expect(tabla.getAllByText('Sin contrato vigente')).toHaveLength(2);
  });
});
