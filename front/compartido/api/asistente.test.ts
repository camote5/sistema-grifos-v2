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

  it('con turnos anteriores los envia en «historial»; sin ellos el cuerpo es solo la pregunta', async () => {
    const cuerpos: unknown[] = [];
    servidor.use(
      http.post(RUTA, async ({ request }) => {
        cuerpos.push(await request.json());
        return HttpResponse.json(RESPUESTA);
      }),
    );
    const asistente = crearAsistente(fuente(), { base: BASE });
    const turno = { pregunta: '¿Cuánto se vendió hoy?', herramienta: 'ventas', periodo: 'hoy' };
    await asistente.preguntar('¿y ayer?', undefined, [turno]);
    await asistente.preguntar('hola', undefined, []);
    expect(cuerpos).toEqual([{ pregunta: '¿y ayer?', historial: [turno] }, { pregunta: 'hola' }]);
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

  it('revisarNovedades pide la revisión con POST y entrega los nuevos con su gesto, su tipo y si son propios', async () => {
    const nuevo = { id: 3, cuando: '2026-11-29T10:00:00-05:00', pregunta: '', inicio: false, respuesta: { ...RESPUESTA, aviso: true, gesto: 'alerta', novedad: 'caja_con_faltante', propio: false } };
    let metodo = '';
    servidor.use(
      http.post(`${BASE}/api/v1/asistente/novedades/revisar`, ({ request }) => {
        metodo = request.method;
        return HttpResponse.json({ nuevos: [nuevo], sinLeer: 1 });
      }),
    );
    const revision = await crearAsistente(fuente(), { base: BASE }).revisarNovedades();
    expect(metodo).toBe('POST');
    expect(revision).toEqual({ nuevos: [nuevo], sinLeer: 1 });
    expect(revision.nuevos[0]!.respuesta.gesto).toBe('alerta');
  });

  it('pendientes lee la lista con GET, con la sesión de quien mira, y un error llega como ErrorDeApi', async () => {
    const pendiente = { clave: 'sunat_sin_entregar:sede', prioridad: 1, tipo: 'sunat_sin_entregar', titulo: 'SUNAT · 2 sin entregar', detalle: 'Hay 2 comprobantes sin entregar a SUNAT.', destino: 'comprobantes', desde: '2026-12-02T08:10:00-05:00', cuenta: 2 };
    let pedido: { metodo: string; autorizacion: string | null } | undefined;
    servidor.use(
      http.get(`${BASE}/api/v1/asistente/pendientes`, ({ request }) => {
        pedido = { metodo: request.method, autorizacion: request.headers.get('Authorization') };
        return HttpResponse.json({ pendientes: [pendiente], total: 1 });
      }),
    );
    expect(await crearAsistente(fuente(), { base: BASE }).pendientes()).toEqual({ pendientes: [pendiente], total: 1 });
    expect(pedido?.metodo).toBe('GET');
    expect(pedido?.autorizacion).toMatch(/^Bearer /);

    servidor.use(http.get(`${BASE}/api/v1/asistente/pendientes`, () => HttpResponse.json({ detail: 'El asistente es para el dueño y el administrador' }, { status: 403 })));
    const error = await crearAsistente(fuente(), { base: BASE })
      .pendientes()
      .catch((e: unknown) => e);
    expect(error).toMatchObject({ estado: 403 });
  });

  describe('en dos tiempos', () => {
    const PROGRESIVA = `${RUTA}/progresivo`;
    const lineas = (...objetos: object[]) =>
      new HttpResponse(objetos.map((o) => `${JSON.stringify(o)}\n`).join(''), { headers: { 'Content-Type': 'application/x-ndjson' } });

    it('entrega primero los datos y cumple con la respuesta completa', async () => {
      servidor.use(http.post(PROGRESIVA, () => lineas({ ...RESPUESTA, etapa: 'datos', parcial: true }, { ...RESPUESTA, respuesta: 'Completa', origen: 'modelo', etapa: 'final' })));
      const parciales: string[] = [];
      const final = await crearAsistente(fuente(), { base: BASE }).preguntarEnDosTiempos('¿Cuánto se vendió?', (p) => parciales.push(p.respuesta));
      expect(parciales).toEqual(['Hola']);
      expect(final).toMatchObject({ respuesta: 'Completa', origen: 'modelo' });
    });

    it('con un asistente sin actualizar (404) pregunta como siempre', async () => {
      const cuerpos: unknown[] = [];
      servidor.use(
        http.post(PROGRESIVA, () => new HttpResponse(null, { status: 404 })),
        http.post(RUTA, async ({ request }) => {
          cuerpos.push(await request.json());
          return HttpResponse.json(RESPUESTA);
        }),
      );
      const parciales: unknown[] = [];
      const turno = { pregunta: '¿ventas?', herramienta: 'ventas' };
      const final = await crearAsistente(fuente(), { base: BASE }).preguntarEnDosTiempos('¿y ayer?', (p) => parciales.push(p), undefined, [turno], true);
      expect(final.respuesta).toBe('Hola');
      expect(parciales).toEqual([]);
      expect(cuerpos).toEqual([{ pregunta: '¿y ayer?', historial: [turno], nueva: true }]);
    });

    it('un error antes de la primera línea llega con su estado y su detalle', async () => {
      servidor.use(http.post(PROGRESIVA, () => HttpResponse.json({ detail: 'Inicia sesión para usar el asistente' }, { status: 401 })));
      const error = await crearAsistente(fuente(null), { base: BASE }).preguntarEnDosTiempos('hola', () => undefined).catch((e: unknown) => e);
      expect(error).toMatchObject({ estado: 401, detalle: 'Inicia sesión para usar el asistente' });
    });

    it('si falla a medio camino o se corta sin la respuesta completa, rechaza', async () => {
      servidor.use(http.post(PROGRESIVA, () => lineas({ ...RESPUESTA, etapa: 'datos' }, { etapa: 'error', detail: 'se cayó' })));
      const parciales: unknown[] = [];
      const error = await crearAsistente(fuente(), { base: BASE }).preguntarEnDosTiempos('hola', (p) => parciales.push(p)).catch((e: unknown) => e);
      expect(parciales).toHaveLength(1);
      expect(error).toMatchObject({ estado: 502, detalle: 'se cayó' });
      servidor.use(http.post(PROGRESIVA, () => lineas({ ...RESPUESTA, etapa: 'datos' })));
      await expect(crearAsistente(fuente(), { base: BASE }).preguntarEnDosTiempos('hola', () => undefined)).rejects.toBeInstanceOf(ErrorDeApi);
    });
  });
});
