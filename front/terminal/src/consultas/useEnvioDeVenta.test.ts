import { act, renderHook, waitFor } from '@testing-library/react';
import { QueryClientProvider } from '@tanstack/react-query';
import { createElement } from 'react';
import type { ReactNode } from 'react';
import { http, HttpResponse, delay } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE } from '../pruebas/arbol';
import { servidor } from '../pruebas/preparar';
import { crearRaiz } from '../raiz';
import { useEnvioDeVenta } from './useEnvioDeVenta';
import type { VentaPorEnviar } from './useEnvioDeVenta';

const VENTA: VentaPorEnviar = {
  items: [{ mangueraId: 11, importe: '100.00' as unknown as number }],
  comprobante: 'BOLETA',
  pagos: [{ medio: 'EFECTIVO', monto: '100' as unknown as number }],
};
const RESUMEN = 'S/ 100.00 de Regular';

type Cuerpo = { uuid: string };

/** Una API que guarda las ventas por uuid: repetir el uuid devuelve la misma venta con 200, como la real. */
function apiDeVentas(fallos: Array<'red' | 'perdida' | '503' | '422-pagos' | 'colgada' | '401' | '409' | '429' | 'parecida'> = []) {
  const recibidas: string[] = [];
  const guardadas = new Map<string, number>();
  const cola = [...fallos];
  servidor.use(
    http.post(`${BASE}/api/v1/ventas`, async ({ request }) => {
      const { uuid } = (await request.json()) as Cuerpo;
      recibidas.push(uuid);
      const fallo = cola.shift();
      if (fallo === 'red') return HttpResponse.error();
      if (fallo === '503') return new HttpResponse(null, { status: 503 });
      if (fallo === '422-pagos') {
        return HttpResponse.json(
          { title: 'Operación no permitida', status: 422, detail: 'Los pagos suman S/ 100.00 y la venta es de S/ 104.50', codigo: 'PAGOS_NO_SUMAN' },
          { status: 422 },
        );
      }
      if (fallo === 'parecida') {
        return HttpResponse.json(
          {
            title: 'Venta parecida',
            status: 409,
            detail: 'Hace 45 s registraste una venta igual. Confirma si es otra venta',
            codigo: 'VENTA_PARECIDA',
            parecida: { ventaId: 30, comprobante: 'B003-152', fechaHora: '2026-11-29T10:00:00-05:00', total: 20, haceSegundos: 45 },
          },
          { status: 409 },
        );
      }
      if (fallo === '401') return HttpResponse.json({ title: 'No autenticado', status: 401, detail: 'Tu sesión venció' }, { status: 401 });
      if (fallo === '409') return HttpResponse.json({ title: 'Conflicto', status: 409, detail: 'Ya existe otra venta con ese identificador' }, { status: 409 });
      if (fallo === '429') return HttpResponse.json({ title: 'Demasiadas peticiones', status: 429, detail: 'Espera un momento' }, { status: 429 });
      if (fallo === 'colgada') await delay('infinite');
      const existente = guardadas.has(uuid);
      if (!existente) guardadas.set(uuid, guardadas.size + 1);
      // La venta quedó registrada, pero la respuesta se perdió por el camino.
      if (fallo === 'perdida') return HttpResponse.error();
      return HttpResponse.json(
        { id: guardadas.get(uuid), uuid, total: 100, estado: 'EMITIDA', comprobante: { numeroCompleto: 'B001-00000007' } },
        { status: existente ? 200 : 201 },
      );
    }),
  );
  return { recibidas, guardadas };
}

function montarHook() {
  const raiz = crearRaiz({ base: BASE });
  const alRegistrar = vi.fn();
  const envoltorio = ({ children }: { children: ReactNode }) => createElement(QueryClientProvider, { client: raiz.consultas }, children);
  const hook = renderHook(() => useEnvioDeVenta({ alRegistrar }), { wrapper: envoltorio });
  return { ...hook, raiz, alRegistrar };
}

const avanzar = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));

const MARCA = 'grifo-venta-pendiente';

describe('useEnvioDeVenta', () => {
  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    sessionStorage.clear();
    servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => new HttpResponse(null, { status: 401 })));
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it('un doble toque envía una sola petición con un solo uuid', async () => {
    const { recibidas } = apiDeVentas();
    const { result } = montarHook();
    act(() => {
      result.current.enviar(VENTA, RESUMEN);
      result.current.enviar(VENTA, RESUMEN);
    });
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(recibidas).toHaveLength(1);
  });

  it('manda el cuerpo con el uuid, los items y el pago, todo como texto', async () => {
    let cuerpo: unknown;
    servidor.use(
      http.post(`${BASE}/api/v1/ventas`, async ({ request }) => {
        cuerpo = await request.json();
        return HttpResponse.json({ id: 1, total: 100 }, { status: 201 });
      }),
    );
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    // confirmaParecida: false dice que esta terminal sabe confirmar: la API puede preguntar por una venta igual.
    expect(cuerpo).toEqual({ uuid: expect.stringMatching(/^[0-9a-f-]{36}$/), items: [{ mangueraId: 11, importe: '100.00' }], comprobante: 'BOLETA', pagos: [{ medio: 'EFECTIVO', monto: '100' }], confirmaParecida: false });
  });

  it('con la red caída dos veces y luego un 200 hace 3 peticiones con el mismo uuid y registra una venta', async () => {
    const { recibidas, guardadas } = apiDeVentas(['red', 'red']);
    const { result, alRegistrar } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    expect(result.current.estado).toMatchObject({ tipo: 'por-confirmar', intento: 2, de: 5, resumen: RESUMEN });
    await avanzar(1_000);
    await waitFor(() => expect(recibidas).toHaveLength(2));
    await waitFor(() => expect(result.current.estado).toMatchObject({ tipo: 'por-confirmar', intento: 3 }));
    await avanzar(2_000);
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(recibidas).toHaveLength(3);
    expect(new Set(recibidas).size).toBe(1);
    expect(guardadas.size).toBe(1);
    expect(alRegistrar).toHaveBeenCalledTimes(1);
  });

  it('un 5xx y un tiempo agotado (10 s) también se reintentan con el mismo uuid', async () => {
    const { recibidas } = apiDeVentas(['503', 'colgada']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    await avanzar(1_000);
    await waitFor(() => expect(recibidas).toHaveLength(2));
    expect(result.current.estado.tipo).toBe('enviando');
    await avanzar(10_000);
    await waitFor(() => expect(result.current.estado).toMatchObject({ tipo: 'por-confirmar', intento: 3 }));
    await avanzar(2_000);
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(new Set(recibidas).size).toBe(1);
  });

  it('si la API registró la venta pero la respuesta se perdió, el reintento recibe la misma venta: una sola fila', async () => {
    const { recibidas, guardadas } = apiDeVentas(['perdida']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    expect(guardadas.size).toBe(1);
    await avanzar(1_000);
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(recibidas).toHaveLength(2);
    expect(new Set(recibidas).size).toBe(1);
    expect(guardadas.size).toBe(1);
    expect(result.current.estado).toMatchObject({ tipo: 'registrada', venta: { id: 1 } });
  });

  it('nunca genera otro uuid ni otra petición mientras la venta está por confirmar', async () => {
    const { recibidas } = apiDeVentas(['red', 'red']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    act(() => result.current.enviar(VENTA, RESUMEN));
    act(() => result.current.enviar(VENTA, RESUMEN));
    expect(recibidas).toHaveLength(1);
  });

  it('tras 5 fallos queda «sin confirmar» con el mismo uuid y «reintentar» lo vuelve a enviar', async () => {
    const { recibidas } = apiDeVentas(['red', 'red', 'red', 'red', 'red']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    for (const espera of [1_000, 2_000, 4_000, 8_000]) {
      await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
      await avanzar(espera);
    }
    await waitFor(() => expect(result.current.estado.tipo).toBe('sin-confirmar'));
    expect(recibidas).toHaveLength(5);
    expect(new Set(recibidas).size).toBe(1);
    // No reintenta por su cuenta.
    await avanzar(60_000);
    expect(recibidas).toHaveLength(5);
    const uuid = (result.current.estado as { uuid: string }).uuid;
    expect(uuid).toBe(recibidas[0]);
    act(() => result.current.reintentar());
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(recibidas).toHaveLength(6);
    expect(recibidas[5]).toBe(uuid);
  });

  it('un 409 VENTA_PARECIDA espera al operador: «sí» reenvía con el mismo uuid y confirmaParecida, «no» libera con uuid nuevo', async () => {
    const { recibidas } = apiDeVentas(['parecida', 'parecida']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('parecida'));
    expect(result.current.estado).toMatchObject({ parecida: { ventaId: 30, comprobante: 'B003-152', total: 20, haceSegundos: 45 } });
    expect(sessionStorage.getItem(MARCA)).toBeNull();

    act(() => result.current.confirmarParecida());
    await waitFor(() => expect(result.current.estado.tipo).toBe('parecida'));
    expect(recibidas).toHaveLength(2);
    expect(recibidas[1]).toBe(recibidas[0]);

    act(() => result.current.cancelarParecida());
    expect(result.current.estado.tipo).toBe('libre');
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(recibidas).toHaveLength(3));
    expect(recibidas[2]).not.toBe(recibidas[0]);
  });

  it('el primer envío lleva confirmaParecida: false y confirmar una venta parecida la registra con true', async () => {
    const cuerpos: Array<Record<string, unknown>> = [];
    apiDeVentas(['parecida']);
    servidor.events.on('request:start', async ({ request }) => {
      if (request.method === 'POST' && request.url.endsWith('/api/v1/ventas')) cuerpos.push((await request.clone().json()) as Record<string, unknown>);
    });
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('parecida'));
    act(() => result.current.confirmarParecida());
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    servidor.events.removeAllListeners();
    expect(cuerpos[0]).toMatchObject({ confirmaParecida: false });
    expect(cuerpos[1]).toMatchObject({ uuid: cuerpos[0]!['uuid'], confirmaParecida: true });
  });

  it('un 4xx es definitivo: muestra el mensaje de la API y el siguiente intento usa un uuid nuevo', async () => {
    const recibidas: string[] = [];
    let respuestas = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/ventas`, async ({ request }) => {
        recibidas.push(((await request.json()) as Cuerpo).uuid);
        respuestas += 1;
        if (respuestas === 1) {
          return HttpResponse.json({ title: 'Regla de negocio', status: 422, detail: 'Abre tu caja antes de vender' }, { status: 422 });
        }
        return HttpResponse.json({ id: 2, total: 100 }, { status: 201 });
      }),
    );
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado).toEqual({ tipo: 'rechazada', mensaje: 'Abre tu caja antes de vender' }));
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(recibidas).toHaveLength(2);
    expect(recibidas[1]).not.toBe(recibidas[0]);
  });

  it('un 422 por «Los pagos suman…» vuelve a cotizar (el precio cambió)', async () => {
    apiDeVentas(['422-pagos']);
    const { result, raiz } = montarHook();
    const invalidar = vi.spyOn(raiz.consultas, 'invalidateQueries');
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado).toMatchObject({ tipo: 'rechazada', mensaje: 'Los pagos suman S/ 100.00 y la venta es de S/ 104.50' }));
    expect(invalidar).toHaveBeenCalledWith({ queryKey: ['terminal', 'cotizacion'] });
  });

  it('al registrar invalida las ventas del turno y el panel', async () => {
    apiDeVentas();
    const { result, raiz } = montarHook();
    const invalidar = vi.spyOn(raiz.consultas, 'invalidateQueries');
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(invalidar).toHaveBeenCalledWith({ queryKey: ['terminal', 'ventas'] });
    expect(invalidar).toHaveBeenCalledWith({ queryKey: ['terminal', 'panel'] });
  });

  // ---- Ola de arreglos ----

  it('I1: tras un intento sin respuesta, un 401 en el reintento NO es «rechazada»: sigue el mismo uuid y se registra', async () => {
    const { recibidas, guardadas } = apiDeVentas(['perdida', '401']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    await avanzar(1_000);
    await waitFor(() => expect(recibidas).toHaveLength(2));
    expect(result.current.estado.tipo).not.toBe('rechazada');
    await waitFor(() => expect(result.current.estado).toMatchObject({ tipo: 'por-confirmar', intento: 3 }));
    await avanzar(2_000);
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(new Set(recibidas).size).toBe(1);
    expect(guardadas.size).toBe(1);
  });

  it('I1: un 429 en el reintento también se reintenta con el mismo uuid', async () => {
    const { recibidas } = apiDeVentas(['red', '429']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    await avanzar(1_000);
    await waitFor(() => expect(result.current.estado).toMatchObject({ tipo: 'por-confirmar', intento: 3 }));
    await avanzar(2_000);
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(new Set(recibidas).size).toBe(1);
  });

  it('I1: un 409 en un reintento muestra el mensaje de la API pero deja la venta sin resolver (mismo uuid, formulario bloqueado)', async () => {
    const { recibidas } = apiDeVentas(['red', '409']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    await avanzar(1_000);
    await waitFor(() => expect(result.current.estado).toMatchObject({ tipo: 'sin-confirmar', mensaje: 'Ya existe otra venta con ese identificador' }));
    expect(new Set(recibidas).size).toBe(1);
    await avanzar(60_000);
    expect(recibidas).toHaveLength(2);
    // Sigue sin resolver: enviar otra venta no genera otro uuid.
    act(() => result.current.enviar(VENTA, RESUMEN));
    expect(recibidas).toHaveLength(2);
  });

  it('I1: un 4xx del PRIMER intento sí libera: nada pudo registrarse, uuid nuevo después', async () => {
    const { recibidas } = apiDeVentas(['409']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('rechazada'));
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(recibidas[1]).not.toBe(recibidas[0]);
  });

  it('M2: el cambio de precio se reconoce por el código PAGOS_NO_SUMAN, no por el texto', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/ventas`, () =>
        HttpResponse.json({ title: 'Operación no permitida', status: 422, detail: 'Texto distinto del mensaje', codigo: 'PAGOS_NO_SUMAN' }, { status: 422 }),
      ),
    );
    const { result, raiz } = montarHook();
    const invalidar = vi.spyOn(raiz.consultas, 'invalidateQueries');
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('rechazada'));
    expect(invalidar).toHaveBeenCalledWith({ queryKey: ['terminal', 'cotizacion'] });
  });

  it('M4: al volver la red (`online`) reintenta de inmediato, sin esperar la cuenta', async () => {
    const { recibidas } = apiDeVentas(['red']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    expect(recibidas).toHaveLength(1);
    act(() => void window.dispatchEvent(new Event('online')));
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'), { timeout: 400 });
    expect(recibidas).toHaveLength(2);
    expect(new Set(recibidas).size).toBe(1);
  });

  it('M4: la cuenta regresiva baja cada segundo', async () => {
    apiDeVentas(['red', 'red']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    await avanzar(1_000);
    await waitFor(() => expect(result.current.estado).toMatchObject({ tipo: 'por-confirmar', proximoEnSegundos: 2 }));
    await avanzar(1_000);
    await waitFor(() => expect(result.current.estado).toMatchObject({ tipo: 'por-confirmar', proximoEnSegundos: 1 }));
  });

  it('M3: «descartar» desde sin-confirmar libera el formulario y la siguiente venta lleva otro uuid', async () => {
    const { recibidas } = apiDeVentas(['red', 'red', 'red', 'red', 'red']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    for (const espera of [1_000, 2_000, 4_000, 8_000]) {
      await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
      await avanzar(espera);
    }
    await waitFor(() => expect(result.current.estado.tipo).toBe('sin-confirmar'));
    act(() => result.current.descartar());
    expect(result.current.estado.tipo).toBe('libre');
    expect(sessionStorage.getItem(MARCA)).toBeNull();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(recibidas[5]).not.toBe(recibidas[0]);
  });

  it('M3: «descartar» fuera de sin-confirmar no hace nada (no libera una venta por confirmar)', async () => {
    const { recibidas } = apiDeVentas(['red']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    act(() => result.current.descartar());
    expect(result.current.estado.tipo).toBe('por-confirmar');
    await avanzar(1_000);
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(new Set(recibidas).size).toBe(1);
  });

  it('M3: si la lista del turno trae la venta (mismo uuid), «resolverComoRegistrada» la da por registrada y avisa una vez', async () => {
    apiDeVentas(['red', 'red', 'red', 'red', 'red']);
    const { result, alRegistrar } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    for (const espera of [1_000, 2_000, 4_000, 8_000]) {
      await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
      await avanzar(espera);
    }
    await waitFor(() => expect(result.current.estado.tipo).toBe('sin-confirmar'));
    const uuid = (result.current.estado as { uuid: string }).uuid;
    act(() => result.current.resolverComoRegistrada({ id: 77, uuid, total: 100 }));
    expect(result.current.estado).toMatchObject({ tipo: 'registrada', venta: { id: 77 } });
    expect(alRegistrar).toHaveBeenCalledTimes(1);
    expect(sessionStorage.getItem(MARCA)).toBeNull();
  });

  it('I2d: guarda solo una marca («1») mientras la venta está sin resolver y la borra al resolverse', async () => {
    apiDeVentas(['red']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    expect(sessionStorage.getItem(MARCA)).toBe('1');
    await waitFor(() => expect(result.current.estado.tipo).toBe('por-confirmar'));
    expect(sessionStorage.getItem(MARCA)).toBe('1');
    // Nada más: ni uuid, ni montos, ni documentos.
    expect(sessionStorage.length).toBe(1);
    await avanzar(1_000);
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    expect(sessionStorage.getItem(MARCA)).toBeNull();
  });

  it('I2d: un rechazo del primer intento borra la marca', async () => {
    apiDeVentas(['409']);
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('rechazada'));
    expect(sessionStorage.getItem(MARCA)).toBeNull();
  });

  it('I2d: si sessionStorage falla, el envío sigue funcionando', async () => {
    apiDeVentas();
    const guardar = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('bloqueado');
    });
    const { result } = montarHook();
    act(() => result.current.enviar(VENTA, RESUMEN));
    await waitFor(() => expect(result.current.estado.tipo).toBe('registrada'));
    guardar.mockRestore();
  });
});
