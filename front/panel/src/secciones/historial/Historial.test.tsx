import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

type Cambio = Record<string, unknown>;

/** `n` cambios, del más reciente (id n) al más antiguo (id 1), como los entrega la API. */
function lote(n: number, entidad = 'TANQUE'): Cambio[] {
  return Array.from({ length: n }, (_, i) => {
    const id = n - i;
    return {
      id,
      fechaHora: '2026-11-22T15:00:00Z',
      usuario: 'ana',
      entidad,
      entidadId: id,
      accion: 'MODIFICAR',
      descripcion: `Cambio ${id}`,
      antes: { nivelMinimoGal: 2000 },
      despues: { nivelMinimoGal: 2500 },
    };
  });
}

function preparar(rol = 'ADMIN', cambios: Cambio[] = lote(250)) {
  const pedidos: URLSearchParams[] = [];
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/historial-configuracion`, ({ request }) => {
      const parametros = new URL(request.url).searchParams;
      pedidos.push(parametros);
      const limite = Number(parametros.get('limite') ?? 100);
      if (!Number.isInteger(limite) || limite < 1 || limite > 500) {
        return HttpResponse.json({ title: 'Datos inválidos', detail: 'limite: debe ser entre 1 y 500' }, { status: 400 });
      }
      const entidad = parametros.get('entidad');
      return HttpResponse.json(cambios.filter((c) => !entidad || c.entidad === entidad).slice(0, limite));
    }),
  );
  return pedidos;
}

const filas = () => screen.getAllByRole('row').slice(1);
const ids = () => filas().map((f) => within(f).getByText(/^Cambio \d+$/).textContent!.replace('Cambio ', ''));

describe('Historial', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('lista fecha, usuario, acción y detalle, y despliega el antes y después de cada cambio', async () => {
    preparar('ADMIN', [
      { id: 3, fechaHora: '2026-11-22T15:00:00Z', usuario: 'ana', entidad: 'ISLA', entidadId: 1, accion: 'ELIMINAR', descripcion: 'Eliminó la isla I-09', antes: { codigo: 'I-09', activo: true }, despues: null },
      { id: 2, fechaHora: '2026-11-22T14:00:00Z', usuario: 'luis', entidad: 'TANQUE', entidadId: 2, accion: 'MODIFICAR', descripcion: 'Cambió el tanque TQ-01', antes: { nivelMinimoGal: 2000, activo: true }, despues: { nivelMinimoGal: 2500, activo: true } },
      { id: 1, fechaHora: '2026-11-22T13:00:00Z', usuario: 'ana', entidad: 'TANQUE', entidadId: 2, accion: 'CREAR', descripcion: 'Registró el tanque TQ-01', antes: null, despues: { codigo: 'TQ-01', capacidadGal: 10000 } },
    ]);
    montar('/historial');
    expect(await screen.findByRole('heading', { level: 1, name: 'Historial de cambios' })).toBeInTheDocument();
    await waitFor(() => expect(filas()).toHaveLength(3));
    const [eliminar, modificar, crear] = filas() as [HTMLElement, HTMLElement, HTMLElement];
    expect(eliminar).toHaveTextContent('22/11/2026 10:00');
    expect(within(eliminar).getByText('Eliminación')).toBeInTheDocument();
    expect(eliminar).toHaveTextContent('Eliminó la isla I-09');
    expect(within(modificar).getByText('Modificación')).toBeInTheDocument();
    expect(modificar).toHaveTextContent('luis');
    expect(within(crear).getByText('Registro')).toBeInTheDocument();

    // «Datos» es un <details>: modificar muestra solo lo que cambió como «antes → después»; registrar, lo nuevo; eliminar, lo que había.
    const datos = (fila: HTMLElement) => fila.querySelector('details')!;
    expect(datos(modificar)).not.toHaveAttribute('open');
    await userEvent.setup().click(within(modificar).getByText(/Ver datos/));
    expect(datos(modificar)).toHaveAttribute('open');
    expect(datos(modificar)).toHaveTextContent('nivelMinimoGal: 2000 → 2500');
    expect(datos(modificar)).toHaveTextContent('activo: true');
    expect(datos(crear)).toHaveTextContent('codigo: TQ-01');
    expect(datos(crear)).toHaveTextContent('capacidadGal: 10000');
    expect(datos(eliminar)).toHaveTextContent('codigo: I-09');
    expect(screen.getByRole('link', { name: 'Historial de cambios' })).toHaveAttribute('aria-current', 'page');
  });

  it('el DUENO también lo ve', async () => {
    preparar('DUENO', lote(2));
    montar('/historial');
    await waitFor(() => expect(filas()).toHaveLength(2));
  });

  it('sin cambios lo dice', async () => {
    preparar('ADMIN', []);
    montar('/historial');
    expect(await screen.findByText('Sin cambios registrados.')).toBeInTheDocument();
  });

  it('filtrar escribe la entidad en la URL y vuelve a pedir con ella y el límite por defecto', async () => {
    const pedidos = preparar('ADMIN', [...lote(3, 'ISLA').map((c) => ({ ...c, id: Number(c.id) + 100 })), ...lote(2, 'TANQUE')]);
    const enrutador = montar('/historial');
    await waitFor(() => expect(filas()).toHaveLength(5));
    expect(pedidos[0]!.get('limite')).toBe('100');
    expect(pedidos[0]!.has('entidad')).toBe(false);

    const usuario = userEvent.setup();
    await usuario.selectOptions(screen.getByLabelText('Mostrar'), 'TANQUE');
    // Nada se aplica hasta «Filtrar».
    expect(pedidos).toHaveLength(1);
    await usuario.click(screen.getByRole('button', { name: 'Filtrar' }));
    await waitFor(() => expect(filas()).toHaveLength(2));
    expect(enrutador.state.location.search).toBe('?entidad=TANQUE');
    expect(pedidos.at(-1)!.get('entidad')).toBe('TANQUE');
    expect(pedidos.at(-1)!.get('limite')).toBe('100');
    expect(screen.getByLabelText('Mostrar')).toHaveValue('TANQUE');
  });

  it('una entidad que no existe en la URL se ignora', async () => {
    const pedidos = preparar('ADMIN', lote(2));
    montar('/historial?entidad=OTRA');
    await waitFor(() => expect(filas()).toHaveLength(2));
    expect(pedidos[0]!.has('entidad')).toBe(false);
  });

  it('«Cargar anteriores» pide 100 más sin repetir filas y desaparece al llegar al final', async () => {
    const pedidos = preparar('ADMIN', lote(250));
    const enrutador = montar('/historial');
    await waitFor(() => expect(filas()).toHaveLength(100));
    expect(ids()[0]).toBe('250');
    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Cargar anteriores' }));
    await waitFor(() => expect(filas()).toHaveLength(200));
    expect(pedidos.at(-1)!.get('limite')).toBe('200');
    expect(enrutador.state.location.search).toBe('?limite=200');
    expect(new Set(ids()).size).toBe(200);
    expect(ids().at(-1)).toBe('51');

    await usuario.click(screen.getByRole('button', { name: 'Cargar anteriores' }));
    await waitFor(() => expect(filas()).toHaveLength(250));
    expect(new Set(ids()).size).toBe(250);
    expect(screen.queryByRole('button', { name: 'Cargar anteriores' })).not.toBeInTheDocument();
  });

  it('con el máximo de 500 cargado avisa que solo se muestran los últimos 500', async () => {
    preparar('ADMIN', lote(600));
    montar('/historial?limite=500');
    await waitFor(() => expect(filas()).toHaveLength(500));
    expect(screen.queryByRole('button', { name: 'Cargar anteriores' })).not.toBeInTheDocument();
    expect(screen.getByText('Se muestran los últimos 500 cambios.')).toBeInTheDocument();
  });

  it.each([
    ['99999', '500'],
    ['99999999999999999999', '500'],
    ['0', '1'],
    ['-5', '1'],
    ['abc', '100'],
    ['12.5', '100'],
  ])('un límite «%s» en la URL se acota a 1..500 antes de pedirlo (pide %s) y no da error', async (escrito, pedido) => {
    const pedidos = preparar('ADMIN', lote(600));
    montar(`/historial?limite=${escrito}`);
    await waitFor(() => expect(filas().length).toBeGreaterThan(0));
    expect(pedidos[0]!.get('limite')).toBe(pedido);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(filas()).toHaveLength(Number(pedido));
  });

  it('un error de la API se muestra con su mensaje y «Reintentar»', async () => {
    estacionesVacias();
    catalogoDeEstaciones();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken()),
      http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
      http.get(`${BASE}/api/v1/historial-configuracion`, () =>
        HttpResponse.json({ title: 'Prohibido', detail: 'La programación del personal es solo del administrador' }, { status: 403 }),
      ),
    );
    montar('/historial');
    expect(await screen.findByRole('alert')).toHaveTextContent('La programación del personal es solo del administrador');
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Reintentar' })).toBeInTheDocument();
  });
});
