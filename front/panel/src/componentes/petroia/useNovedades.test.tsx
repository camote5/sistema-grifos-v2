import type { RevisionDeAvisos, TurnoGuardado } from '@grifo/compartido/api';
import { EnVivoProvider } from '@grifo/compartido/en-vivo';
import { QueryClient, QueryClientProvider, focusManager } from '@tanstack/react-query';
import { act, renderHook } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { iniciarClienteApi } from '../../consultas/cliente';
import { CLAVE_AVISOS } from '../../consultas/useAvisosDelAsistente';
import { BASE, FuenteFalsa } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';
import { ChatProvider } from '../../secciones/asistente/ChatProvider';
import { useChat } from '../../secciones/asistente/useChat';
import { useNovedades } from './useNovedades';

function novedad(id: number): TurnoGuardado {
  return {
    id,
    cuando: '2026-11-29T09:00:00-05:00',
    pregunta: '',
    inicio: false,
    respuesta: { respuesta: `novedad ${id}`, origen: 'plantilla', herramienta: 'novedad', verificada: true, generadoEn: '2026-11-29T09:00:00-05:00', aviso: true, gesto: 'alerta' },
  };
}

/** El hook con sus proveedores; el cliente de consultas reintenta una vez, como el del panel (`raiz.ts`). */
function montarHook() {
  iniciarClienteApi({ token: async () => 't', renovarTrasRechazo: async () => null }, BASE);
  const cliente = new QueryClient({ defaultOptions: { queries: { retry: 1, staleTime: 10_000 } } });
  const envoltura = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={cliente}>
      <EnVivoProvider pedirTicket={async () => 't'} abrir={(url) => new FuenteFalsa(url) as unknown as EventSource}>
        <ChatProvider>{children}</ChatProvider>
      </EnVivoProvider>
    </QueryClientProvider>
  );
  const hook = renderHook(
    () => {
      useNovedades();
      return useChat();
    },
    { wrapper: envoltura },
  );
  return { ...hook, cliente };
}

const textos = (chat: ReturnType<typeof useChat>) => chat.mensajes.flatMap((m) => (m.tipo === 'asistente' ? [m.texto] : []));

describe('useNovedades', () => {
  beforeEach(() => {
    FuenteFalsa.todas = [];
    // Un sinLeer mayor que lo recibido hace pedir el historial (lo que se llevó otra pestaña): aquí está vacío.
    servidor.use(http.get(`${BASE}/api/v1/asistente/historial`, () => HttpResponse.json({ turnos: [], hayMas: false })));
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'], shouldAdvanceTime: true });
  });
  afterEach(() => {
    vi.useRealTimers();
    focusManager.setFocused(undefined);
  });

  it('pide la revisión cada 20 segundos y al llegar el evento novedad', async () => {
    const respuestas: RevisionDeAvisos[] = [
      { nuevos: [novedad(1)], sinLeer: 1 },
      { nuevos: [novedad(2)], sinLeer: 2 },
      { nuevos: [novedad(3)], sinLeer: 3 },
    ];
    let pedidos = 0;
    servidor.use(
      // La revisión de avisos del menú, al entrar, dice lo mismo que la primera de novedades: el contador es uno solo.
      http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => HttpResponse.json({ nuevos: [], sinLeer: 1 })),
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () => {
        pedidos += 1;
        return HttpResponse.json(respuestas[pedidos - 1] ?? { nuevos: [], sinLeer: 3 });
      }),
    );
    const { result, cliente } = montarHook();
    await vi.waitFor(() => expect(pedidos).toBe(1));
    await vi.waitFor(() => expect(textos(result.current)).toEqual(['novedad 1']));
    // El número rojo es el del servidor: va a la caché de avisos, que también lee el menú.
    await vi.waitFor(() => expect(cliente.getQueryData<RevisionDeAvisos>(CLAVE_AVISOS)?.sinLeer).toBe(1));

    await act(() => vi.advanceTimersByTimeAsync(19_000));
    expect(pedidos).toBe(1);
    await act(() => vi.advanceTimersByTimeAsync(1_500));
    await vi.waitFor(() => expect(pedidos).toBe(2));
    await vi.waitFor(() => expect(textos(result.current)).toEqual(['novedad 1', 'novedad 2']));
    expect(result.current.nuevos).toBe(2);

    // La sede avisa por la conexión en vivo: se revisa sin esperar los 20 s.
    await vi.waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    act(() => FuenteFalsa.todas[0]!.emitir('open'));
    act(() => FuenteFalsa.todas[0]!.emitir('novedad'));
    await vi.waitFor(() => expect(pedidos).toBe(3));
    await vi.waitFor(() => expect(textos(result.current)).toEqual(['novedad 1', 'novedad 2', 'novedad 3']));
    await vi.waitFor(() => expect(cliente.getQueryData<RevisionDeAvisos>(CLAVE_AVISOS)?.sinLeer).toBe(3));
  });

  it('si la revisión falla no muestra error y vuelve a intentar a los 20 segundos', async () => {
    let pedidos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => HttpResponse.json({ nuevos: [], sinLeer: 4 })),
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () => {
        pedidos += 1;
        return pedidos === 1 ? new HttpResponse(null, { status: 503 }) : HttpResponse.json({ nuevos: [novedad(7)], sinLeer: 5 });
      }),
    );
    const { result, cliente } = montarHook();
    await vi.waitFor(() => expect(pedidos).toBe(1));
    await vi.waitFor(() => expect(cliente.getQueryData<RevisionDeAvisos>(CLAVE_AVISOS)?.sinLeer).toBe(4));
    // Sin tormenta de reintentos: el fallo espera al siguiente turno de 20 s, y no toca el contador ni el chat.
    await act(() => vi.advanceTimersByTimeAsync(10_000));
    expect(pedidos).toBe(1);
    expect(cliente.getQueryData<RevisionDeAvisos>(CLAVE_AVISOS)?.sinLeer).toBe(4);
    expect(result.current.mensajes).toEqual([]);

    await act(() => vi.advanceTimersByTimeAsync(10_500));
    await vi.waitFor(() => expect(pedidos).toBe(2));
    await vi.waitFor(() => expect(textos(result.current)).toEqual(['novedad 7']));
    expect(cliente.getQueryData<RevisionDeAvisos>(CLAVE_AVISOS)?.sinLeer).toBe(5);
  });

  it('la revisión de avisos sigue su cadencia de 10 minutos aunque las novedades se pidan cada 20 s', async () => {
    let avisos = 0;
    let novedades = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => {
        avisos += 1;
        return HttpResponse.json({ nuevos: [], sinLeer: 2 });
      }),
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () => {
        novedades += 1;
        return HttpResponse.json({ nuevos: [], sinLeer: 2 });
      }),
    );
    montarHook();
    await vi.waitFor(() => expect(avisos).toBe(1));
    // Diez minutos en vueltas de 20 s: cada revisión de novedades responde antes de la siguiente.
    for (let vuelta = 0; vuelta < 30; vuelta += 1) {
      await act(() => vi.advanceTimersByTimeAsync(20_000));
    }
    await act(() => vi.advanceTimersByTimeAsync(1_000));
    await vi.waitFor(() => expect(avisos).toBe(2));
    expect(novedades).toBeGreaterThanOrEqual(30);
  });

  it('escribir sinLeer en la caché y marcar como leído no retrasan la revisión de avisos de los 10 minutos', async () => {
    let avisos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/avisos/revisar`, () => {
        avisos += 1;
        return HttpResponse.json({ nuevos: [], sinLeer: 0 });
      }),
    );
    const { result, cliente } = montarHook();
    await vi.waitFor(() => expect(avisos).toBe(1));
    // Cada minuto cambia el número (un turno con movimiento) y cada tres se abre el chat: nada de eso reinicia la espera.
    for (let minuto = 1; minuto <= 10; minuto += 1) {
      await act(() => vi.advanceTimersByTimeAsync(60_000));
      if (minuto === 10) break;
      act(() => {
        cliente.setQueryData<RevisionDeAvisos>(CLAVE_AVISOS, (previo) => (previo === undefined ? previo : { ...previo, sinLeer: minuto }));
      });
      if (minuto % 3 === 0) act(() => result.current.marcarLeidos());
    }
    await act(() => vi.advanceTimersByTimeAsync(1_000));
    await vi.waitFor(() => expect(avisos).toBe(2));
  });

  it('con la pestaña oculta no revisa, ni cada 20 s ni con el evento novedad; al volver revisa una vez', async () => {
    let pedidos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () => {
        pedidos += 1;
        return HttpResponse.json({ nuevos: [], sinLeer: 0 });
      }),
    );
    montarHook();
    await vi.waitFor(() => expect(pedidos).toBe(1));
    await vi.waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    act(() => FuenteFalsa.todas[0]!.emitir('open'));
    act(() => focusManager.setFocused(false));
    await act(() => vi.advanceTimersByTimeAsync(45_000));
    act(() => FuenteFalsa.todas[0]!.emitir('novedad'));
    await act(() => vi.advanceTimersByTimeAsync(1_000));
    expect(pedidos).toBe(1);
    act(() => focusManager.setFocused(true));
    await vi.waitFor(() => expect(pedidos).toBe(2));
    await act(() => vi.advanceTimersByTimeAsync(1_000));
    expect(pedidos).toBe(2);
  });

  it('un evento novedad con la pestaña oculta un momento se revisa al volver, aunque la revisión no haya vencido', async () => {
    let pedidos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () => {
        pedidos += 1;
        return HttpResponse.json(pedidos === 1 ? { nuevos: [], sinLeer: 0 } : { nuevos: [novedad(4)], sinLeer: 1 });
      }),
    );
    const { result } = montarHook();
    await vi.waitFor(() => expect(pedidos).toBe(1));
    await vi.waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    act(() => FuenteFalsa.todas[0]!.emitir('open'));
    act(() => focusManager.setFocused(false));
    act(() => FuenteFalsa.todas[0]!.emitir('novedad'));
    await act(() => vi.advanceTimersByTimeAsync(2_000));
    expect(pedidos).toBe(1);
    // Menos que los 10 s de staleTime: sin marcarla, volver no la pediría.
    act(() => focusManager.setFocused(true));
    await vi.waitFor(() => expect(pedidos).toBe(2));
    await vi.waitFor(() => expect(textos(result.current)).toEqual(['novedad 4']));
  });

  it('una revisión que trae sus nuevos no pide el historial', async () => {
    let historiales = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, () => HttpResponse.json({ nuevos: [novedad(1), novedad(2)], sinLeer: 2 })),
      http.get(`${BASE}/api/v1/asistente/historial`, () => {
        historiales += 1;
        return HttpResponse.json({ turnos: [], hayMas: false });
      }),
    );
    const { result } = montarHook();
    await vi.waitFor(() => expect(result.current.nuevos).toBe(2));
    await act(() => vi.advanceTimersByTimeAsync(1_000));
    expect(historiales).toBe(0);
  });

  it('un evento novedad durante una revisión en curso pide otra al terminar, sin esperar los 20 s', async () => {
    let soltar: () => void = () => undefined;
    const enCurso = new Promise<void>((resolver) => {
      soltar = resolver;
    });
    let pedidos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, async () => {
        pedidos += 1;
        if (pedidos === 1) {
          // Esta revisión salió antes de que la sede anotara la novedad: no la trae.
          await enCurso;
          return HttpResponse.json({ nuevos: [], sinLeer: 0 });
        }
        return HttpResponse.json({ nuevos: [novedad(9)], sinLeer: 1 });
      }),
    );
    const { result } = montarHook();
    await vi.waitFor(() => expect(pedidos).toBe(1));
    await vi.waitFor(() => expect(FuenteFalsa.todas).toHaveLength(1));
    act(() => FuenteFalsa.todas[0]!.emitir('open'));
    act(() => FuenteFalsa.todas[0]!.emitir('novedad'));
    // No se cancela ni se duplica la que va: sigue una sola.
    expect(pedidos).toBe(1);
    soltar();
    await vi.waitFor(() => expect(pedidos).toBe(2), { timeout: 2_000 });
    await vi.waitFor(() => expect(textos(result.current)).toEqual(['novedad 9']));
  });
});
