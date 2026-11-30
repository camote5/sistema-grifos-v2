import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { crearConexion } from './conexion';
import type { EstadoDeConexion } from './conexion';

// EventSource simulado: registra instancias para comprobar que nunca hay dos abiertas.
class EventSourceFalso {
  static instancias: EventSourceFalso[] = [];
  abierto = true;
  oyentes = new Map<string, Array<(e: unknown) => void>>();
  constructor(public url: string) {
    EventSourceFalso.instancias.push(this);
  }
  addEventListener(nombre: string, fn: (e: unknown) => void) {
    this.oyentes.set(nombre, [...(this.oyentes.get(nombre) ?? []), fn]);
  }
  close() {
    this.abierto = false;
  }
  emitir(nombre: string) {
    this.oyentes.get(nombre)?.forEach((fn) => fn({ type: nombre }));
  }
  static abiertas() {
    return EventSourceFalso.instancias.filter((i) => i.abierto).length;
  }
  static ultima() {
    return EventSourceFalso.instancias[EventSourceFalso.instancias.length - 1]!;
  }
}

function armar(esperas?: number[]) {
  let n = 0;
  const pedirTicket = vi.fn(async () => `t${++n}`);
  const abrir = vi.fn((url: string) => new EventSourceFalso(url) as unknown as EventSource);
  const conexion = crearConexion({ pedirTicket, abrir, esperas });
  const estados: EstadoDeConexion[] = [];
  conexion.alCambiarEstado((e) => estados.push(e));
  return { conexion, pedirTicket, abrir, estados };
}

describe('crearConexion', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    EventSourceFalso.instancias = [];
  });
  afterEach(() => vi.useRealTimers());

  it('abre con el ticket y pasa a en-vivo; entrega eventos nombrados', async () => {
    const { conexion, abrir, estados } = armar();
    const recibidos: string[] = [];
    conexion.alRecibir('venta', () => recibidos.push('venta'));
    conexion.iniciar();
    await vi.advanceTimersByTimeAsync(0);
    expect(abrir).toHaveBeenCalledWith('/api/v1/eventos?ticket=t1');
    EventSourceFalso.ultima().emitir('open');
    EventSourceFalso.ultima().emitir('venta');
    expect(estados).toEqual(['en-vivo']);
    expect(recibidos).toEqual(['venta']);
  });

  it('al caer pasa a respaldo y reintenta con 1, 2 y 4 s con ticket nuevo, sin dos abiertos', async () => {
    const { conexion, pedirTicket, estados } = armar();
    conexion.iniciar();
    await vi.advanceTimersByTimeAsync(0);
    EventSourceFalso.ultima().emitir('open');
    EventSourceFalso.ultima().emitir('error');
    expect(estados).toEqual(['en-vivo', 'respaldo']);
    expect(EventSourceFalso.abiertas()).toBe(0);

    await vi.advanceTimersByTimeAsync(999);
    expect(pedirTicket).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(pedirTicket).toHaveBeenCalledTimes(2);
    expect(EventSourceFalso.abiertas()).toBe(1);

    EventSourceFalso.ultima().emitir('error');
    await vi.advanceTimersByTimeAsync(1999);
    expect(pedirTicket).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(1);
    expect(pedirTicket).toHaveBeenCalledTimes(3);

    EventSourceFalso.ultima().emitir('error');
    await vi.advanceTimersByTimeAsync(4000);
    expect(pedirTicket).toHaveBeenCalledTimes(4);
    expect(EventSourceFalso.instancias.map((i) => i.url)).toEqual([
      '/api/v1/eventos?ticket=t1',
      '/api/v1/eventos?ticket=t2',
      '/api/v1/eventos?ticket=t3',
      '/api/v1/eventos?ticket=t4',
    ]);
    expect(EventSourceFalso.abiertas()).toBe(1);
  });

  it('al reconectar vuelve a en-vivo y reinicia las esperas', async () => {
    const { conexion, estados } = armar();
    conexion.iniciar();
    await vi.advanceTimersByTimeAsync(0);
    EventSourceFalso.ultima().emitir('error');
    await vi.advanceTimersByTimeAsync(1000);
    EventSourceFalso.ultima().emitir('error');
    await vi.advanceTimersByTimeAsync(2000);
    EventSourceFalso.ultima().emitir('open');
    expect(estados.at(-1)).toBe('en-vivo');
    EventSourceFalso.ultima().emitir('error');
    const antes = EventSourceFalso.instancias.length;
    await vi.advanceTimersByTimeAsync(1000);
    expect(EventSourceFalso.instancias.length).toBe(antes + 1);
  });

  it('las esperas se detienen en el ultimo valor', async () => {
    const { conexion, pedirTicket } = armar([1, 2]);
    conexion.iniciar();
    await vi.advanceTimersByTimeAsync(0);
    for (const espera of [1000, 2000, 2000, 2000]) {
      EventSourceFalso.ultima().emitir('error');
      const n = pedirTicket.mock.calls.length;
      await vi.advanceTimersByTimeAsync(espera);
      expect(pedirTicket.mock.calls.length).toBe(n + 1);
    }
  });

  it('un ticket que falla cuenta como intento fallido: respaldo y sigue con esperas', async () => {
    const pedirTicket = vi
      .fn<() => Promise<string>>()
      .mockRejectedValueOnce(new Error('401'))
      .mockResolvedValue('t2');
    const abrir = vi.fn((url: string) => new EventSourceFalso(url) as unknown as EventSource);
    const conexion = crearConexion({ pedirTicket, abrir });
    const estados: EstadoDeConexion[] = [];
    conexion.alCambiarEstado((e) => estados.push(e));
    conexion.iniciar();
    await vi.advanceTimersByTimeAsync(0);
    expect(estados).toEqual(['respaldo']);
    expect(abrir).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(1000);
    expect(abrir).toHaveBeenCalledWith('/api/v1/eventos?ticket=t2');
  });

  it('cerrar() cierra la conexion y no reintenta', async () => {
    const { conexion, pedirTicket } = armar();
    conexion.iniciar();
    await vi.advanceTimersByTimeAsync(0);
    EventSourceFalso.ultima().emitir('error');
    conexion.cerrar();
    await vi.advanceTimersByTimeAsync(60_000);
    expect(pedirTicket).toHaveBeenCalledTimes(1);

    const otra = armar();
    otra.conexion.iniciar();
    await vi.advanceTimersByTimeAsync(0);
    otra.conexion.cerrar();
    expect(EventSourceFalso.abiertas()).toBe(0);
    EventSourceFalso.ultima().emitir('error');
    await vi.advanceTimersByTimeAsync(60_000);
    expect(otra.pedirTicket).toHaveBeenCalledTimes(1);
  });

  it('entrega el evento novedad (PetroIA) a quien lo escucha y a nadie más', async () => {
    const { conexion } = armar();
    const recibidos: string[] = [];
    conexion.alRecibir('novedad', () => recibidos.push('novedad'));
    conexion.alRecibir('venta', () => recibidos.push('venta'));
    conexion.iniciar();
    await vi.advanceTimersByTimeAsync(0);
    EventSourceFalso.ultima().emitir('open');
    EventSourceFalso.ultima().emitir('novedad');
    expect(recibidos).toEqual(['novedad']);
  });
});
