import { http, HttpResponse } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import { servidor } from '../pruebas/preparar';
import { crearAsistente } from './asistente';
import type { FuenteDeToken } from './cliente';
import { ErrorDeApi } from './errores';

const BASE = 'http://api.prueba';
const RUTA = `${BASE}/api/v1/asistente/preguntar`;
const RESPUESTA = { respuesta: 'Hola', origen: 'plantilla', herramienta: 'ventas', verificada: true, generadoEn: '2026-11-22T19:05:00-05:00' };

function fuente(renovado: string | null = 'nuevo'): FuenteDeToken & { renovarTrasRechazo: ReturnType<typeof vi.fn> } {
  return { token: async () => 'abc', renovarTrasRechazo: vi.fn(async () => renovado) };
}

describe('asistente', () => {
  it('manda la pregunta como JSON con el token y la cabecera de navegador', async () => {
    let visto: { cuerpo: unknown; cabeceras: Headers } | undefined;
    servidor.use(
      http.post(RUTA, async ({ request }) => {
        visto = { cuerpo: await request.json(), cabeceras: request.headers };
        return HttpResponse.json(RESPUESTA);
      }),
    );
    const respuesta = await crearAsistente(fuente(), { base: BASE }).preguntar('¿Cuánto se vendió?');
    expect(respuesta.respuesta).toBe('Hola');
    expect(visto?.cuerpo).toEqual({ pregunta: '¿Cuánto se vendió?' });
    expect(visto?.cabeceras.get('Authorization')).toBe('Bearer abc');
    expect(visto?.cabeceras.get('X-Grifo-Cliente')).toBe('navegador');
  });

  it('ante un 401 renueva la sesion una vez y repite la pregunta con el token nuevo', async () => {
    const tokens: Array<string | null> = [];
    servidor.use(
      http.post(RUTA, ({ request }) => {
        tokens.push(request.headers.get('Authorization'));
        return tokens.length === 1 ? new HttpResponse(null, { status: 401 }) : HttpResponse.json(RESPUESTA);
      }),
    );
    const sesion = fuente('nuevo');
    await crearAsistente(sesion, { base: BASE }).preguntar('hola');
    expect(tokens).toEqual(['Bearer abc', 'Bearer nuevo']);
    expect(sesion.renovarTrasRechazo).toHaveBeenCalledTimes(1);
  });

  it('el {detail} de un error del servicio se vuelve ErrorDeApi', async () => {
    servidor.use(http.post(RUTA, () => HttpResponse.json({ detail: 'Inicia sesión para usar el asistente' }, { status: 401 })));
    const error = await crearAsistente(fuente(null), { base: BASE }).preguntar('hola').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ErrorDeApi);
    expect(error).toMatchObject({ estado: 401, detalle: 'Inicia sesión para usar el asistente' });
  });

  it('un 503 sin cuerpo da ErrorDeApi con mensaje generico', async () => {
    servidor.use(http.post(RUTA, () => new HttpResponse(null, { status: 503 })));
    const error = await crearAsistente(fuente(), { base: BASE }).preguntar('hola').catch((e: unknown) => e);
    expect(error).toMatchObject({ estado: 503 });
  });

  it('una señal abortada rechaza la pregunta', async () => {
    servidor.use(http.post(RUTA, async () => new Promise<Response>(() => undefined)));
    const control = new AbortController();
    const pendiente = crearAsistente(fuente(), { base: BASE }).preguntar('hola', control.signal);
    control.abort();
    await expect(pendiente).rejects.toMatchObject({ name: 'AbortError' });
  });
});
