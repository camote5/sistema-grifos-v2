import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, render, renderHook } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { EnVivoProvider } from './EnVivoProvider';
import { useAlRecibir, useEnVivo, useEstadoDeConexion, useIntervaloDeRespaldo } from './useEnVivo';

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
}

const ultima = () => EventSourceFalso.instancias[EventSourceFalso.instancias.length - 1]!;

function envoltura(cliente: QueryClient) {
  return ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={cliente}>
      <EnVivoProvider
        pedirTicket={async () => 't'}
        abrir={(url) => new EventSourceFalso(url) as unknown as EventSource}
      >
        {children}
      </EnVivoProvider>
    </QueryClientProvider>
  );
}

describe('useEnVivo', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    EventSourceFalso.instancias = [];
  });
  afterEach(() => vi.useRealTimers());

  it('con cadaMs invalida una vez ante 3 eventos seguidos y otra pasados 5 s', async () => {
    const cliente = new QueryClient();
    const invalidar = vi.spyOn(cliente, 'invalidateQueries');
    renderHook(() => useEnVivo({ venta: [['ventas'], ['caja']] }, { cadaMs: 5000 }), {
      wrapper: envoltura(cliente),
    });
    await act(() => vi.advanceTimersByTimeAsync(0));
    act(() => ultima().emitir('open'));
    // El 'open' inicial pone al día las claves y abre su ventana: se deja pasar antes de medir lo que sigue.
    await act(() => vi.advanceTimersByTimeAsync(5000));
    invalidar.mockClear();

    act(() => {
      ultima().emitir('venta');
      ultima().emitir('venta');
      ultima().emitir('venta');
    });
    expect(invalidar.mock.calls.map((c) => c[0]?.queryKey)).toEqual([['ventas'], ['caja']]);

    await act(() => vi.advanceTimersByTimeAsync(5000));
    expect(invalidar).toHaveBeenCalledTimes(4);
    await act(() => vi.advanceTimersByTimeAsync(20_000));
    expect(invalidar).toHaveBeenCalledTimes(4);
  });

  it('la ventana es por clave: 5 tipos de evento sobre la misma clave invalidan una vez y otra al cierre', async () => {
    const cliente = new QueryClient();
    const invalidar = vi.spyOn(cliente, 'invalidateQueries');
    const clave = ['monitoreo', 'estaciones'];
    renderHook(
      () =>
        useEnVivo(
          { venta: [clave], caja: [clave], precio: [clave], bloqueo: [clave], comprobante: [clave] },
          { cadaMs: 5000 },
        ),
      { wrapper: envoltura(cliente) },
    );
    await act(() => vi.advanceTimersByTimeAsync(0));
    act(() => ultima().emitir('open'));
    await act(() => vi.advanceTimersByTimeAsync(5000));
    invalidar.mockClear();

    act(() => {
      for (const evento of ['venta', 'caja', 'precio', 'bloqueo', 'comprobante']) ultima().emitir(evento);
    });
    expect(invalidar).toHaveBeenCalledTimes(1);

    await act(() => vi.advanceTimersByTimeAsync(5000));
    expect(invalidar).toHaveBeenCalledTimes(2);
    await act(() => vi.advanceTimersByTimeAsync(20_000));
    expect(invalidar).toHaveBeenCalledTimes(2);
  });

  it('al volver a en-vivo desde respaldo invalida cada clave del mapa una vez (eventos perdidos)', async () => {
    const cliente = new QueryClient();
    const invalidar = vi.spyOn(cliente, 'invalidateQueries');
    renderHook(() => useEnVivo({ venta: [['ventas'], ['caja']], caja: [['caja']] }), {
      wrapper: envoltura(cliente),
    });
    await act(() => vi.advanceTimersByTimeAsync(0));
    act(() => ultima().emitir('open'));
    invalidar.mockClear();

    act(() => ultima().emitir('error'));
    expect(invalidar).not.toHaveBeenCalled();
    await act(() => vi.advanceTimersByTimeAsync(1000));
    act(() => ultima().emitir('open'));
    expect(invalidar.mock.calls.map((c) => c[0]?.queryKey)).toEqual([['ventas'], ['caja']]);
  });

  it('un evento poco despues de abrir la conexion cae en la ventana de la puesta al dia: una sola invalidacion al cierre', async () => {
    const cliente = new QueryClient();
    const invalidar = vi.spyOn(cliente, 'invalidateQueries');
    renderHook(() => useEnVivo({ venta: [['ventas']] }, { cadaMs: 5000 }), { wrapper: envoltura(cliente) });
    await act(() => vi.advanceTimersByTimeAsync(0));
    act(() => ultima().emitir('open'));
    expect(invalidar).toHaveBeenCalledTimes(1); // puesta al día

    await act(() => vi.advanceTimersByTimeAsync(1000));
    act(() => {
      ultima().emitir('venta');
      ultima().emitir('venta');
    });
    expect(invalidar).toHaveBeenCalledTimes(1); // sin consulta inmediata extra

    await act(() => vi.advanceTimersByTimeAsync(3999));
    expect(invalidar).toHaveBeenCalledTimes(1);
    await act(() => vi.advanceTimersByTimeAsync(1));
    expect(invalidar).toHaveBeenCalledTimes(2); // una al cerrar la ventana
    await act(() => vi.advanceTimersByTimeAsync(20_000));
    expect(invalidar).toHaveBeenCalledTimes(2);
  });

  it('eventos no mapeados no invalidan', async () => {
    const cliente = new QueryClient();
    const invalidar = vi.spyOn(cliente, 'invalidateQueries');
    renderHook(() => useEnVivo({ venta: [['ventas']] }), { wrapper: envoltura(cliente) });
    await act(() => vi.advanceTimersByTimeAsync(0));
    act(() => ultima().emitir('precio'));
    expect(invalidar).not.toHaveBeenCalled();
  });

  it('el estado y el intervalo de respaldo siguen a la conexion; se cierra al desmontar', async () => {
    const cliente = new QueryClient();
    const { result, unmount } = renderHook(
      () => ({ estado: useEstadoDeConexion(), intervalo: useIntervaloDeRespaldo() }),
      { wrapper: envoltura(cliente) },
    );
    expect(result.current).toEqual({ estado: 'conectando', intervalo: false });
    await act(() => vi.advanceTimersByTimeAsync(0));
    act(() => ultima().emitir('open'));
    expect(result.current).toEqual({ estado: 'en-vivo', intervalo: false });
    act(() => ultima().emitir('error'));
    expect(result.current).toEqual({ estado: 'respaldo', intervalo: 30_000 });
    await act(() => vi.advanceTimersByTimeAsync(1000));
    unmount();
    expect(ultima().abierto).toBe(false);
  });

  it('usarlo sin EnVivoProvider falla con un mensaje claro', () => {
    const consola = vi.spyOn(console, 'error').mockImplementation(() => {});
    expect(() => render(<Sonda />)).toThrow('<EnVivoProvider>');
    consola.mockRestore();
  });
});

function Sonda() {
  useEstadoDeConexion();
  return null;
}

describe('useAlRecibir', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    EventSourceFalso.instancias = [];
  });
  afterEach(() => vi.useRealTimers());

  it('llama a fn por cada evento de la lista, sin datos y sin invalidar nada', async () => {
    const cliente = new QueryClient();
    const invalidar = vi.spyOn(cliente, 'invalidateQueries');
    const fn = vi.fn();
    renderHook(() => useAlRecibir(['venta', 'comprobante'], fn), { wrapper: envoltura(cliente) });
    await act(() => vi.advanceTimersByTimeAsync(0));
    act(() => ultima().emitir('open'));

    act(() => {
      ultima().emitir('venta');
      ultima().emitir('venta');
      ultima().emitir('comprobante');
      ultima().emitir('caja');
    });
    expect(fn).toHaveBeenCalledTimes(3);
    expect(fn).toHaveBeenCalledWith();
    expect(invalidar).not.toHaveBeenCalled();
  });

  it('usa siempre la última fn y deja de escuchar al desmontar', async () => {
    const cliente = new QueryClient();
    const primera = vi.fn();
    const segunda = vi.fn();
    const { rerender, unmount } = renderHook(({ fn }) => useAlRecibir(['venta'], fn), {
      wrapper: envoltura(cliente),
      initialProps: { fn: primera },
    });
    await act(() => vi.advanceTimersByTimeAsync(0));
    act(() => ultima().emitir('open'));
    rerender({ fn: segunda });
    act(() => ultima().emitir('venta'));
    expect(primera).not.toHaveBeenCalled();
    expect(segunda).toHaveBeenCalledTimes(1);

    unmount();
    act(() => ultima().emitir('venta'));
    expect(segunda).toHaveBeenCalledTimes(1);
  });
});
