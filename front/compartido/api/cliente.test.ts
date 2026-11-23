import { http, HttpResponse } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import { servidor } from '../pruebas/preparar';
import { crearClienteApi, leerSiguiente, type FuenteDeToken } from './cliente';
import { ErrorDeApi, exigir } from './errores';

const BASE = 'http://api.prueba';

function fuente(tokens: Array<string | null>, renovado: string | null = 'nuevo'): FuenteDeToken & {
  renovarTrasRechazo: ReturnType<typeof vi.fn>;
} {
  let i = 0;
  return {
    token: async () => tokens[Math.min(i++, tokens.length - 1)] ?? null,
    renovarTrasRechazo: vi.fn(async () => renovado),
  };
}

describe('cliente de la api', () => {
  it('cada peticion lleva X-Grifo-Cliente y el Authorization del token', async () => {
    let cabeceras: Headers | undefined;
    servidor.use(
      http.get(`${BASE}/api/v1/ventas`, ({ request }) => {
        cabeceras = request.headers;
        return HttpResponse.json([]);
      }),
    );
    const cliente = crearClienteApi(fuente(['abc']), { base: BASE });
    await cliente.GET('/api/v1/ventas');
    expect(cabeceras?.get('X-Grifo-Cliente')).toBe('navegador');
    expect(cabeceras?.get('Authorization')).toBe('Bearer abc');
  });

  it('sin token no manda Authorization', async () => {
    let cabeceras: Headers | undefined;
    servidor.use(
      http.get(`${BASE}/api/v1/ventas`, ({ request }) => {
        cabeceras = request.headers;
        return HttpResponse.json([]);
      }),
    );
    await crearClienteApi(fuente([null]), { base: BASE }).GET('/api/v1/ventas');
    expect(cabeceras?.has('Authorization')).toBe(false);
    expect(cabeceras?.get('X-Grifo-Cliente')).toBe('navegador');
  });

  it('un 401 renueva una vez y repite con el token nuevo', async () => {
    const vistos: Array<string | null> = [];
    servidor.use(
      http.get(`${BASE}/api/v1/ventas`, ({ request }) => {
        const auth = request.headers.get('Authorization');
        vistos.push(auth);
        return auth === 'Bearer nuevo' ? HttpResponse.json([]) : new HttpResponse(null, { status: 401 });
      }),
    );
    const sesion = fuente(['viejo']);
    const { response } = await crearClienteApi(sesion, { base: BASE }).GET('/api/v1/ventas');
    expect(response.status).toBe(200);
    expect(vistos).toEqual(['Bearer viejo', 'Bearer nuevo']);
    expect(sesion.renovarTrasRechazo).toHaveBeenCalledTimes(1);
    // Recibe el token exacto que llevaba la petición rechazada.
    expect(sesion.renovarTrasRechazo).toHaveBeenCalledWith('viejo');
  });

  it('si el reintento vuelve a dar 401, lo devuelve sin otra renovacion', async () => {
    let llamadas = 0;
    servidor.use(
      http.get(`${BASE}/api/v1/ventas`, () => {
        llamadas++;
        return new HttpResponse(null, { status: 401 });
      }),
    );
    const sesion = fuente(['viejo']);
    const { response } = await crearClienteApi(sesion, { base: BASE }).GET('/api/v1/ventas');
    expect(response.status).toBe(401);
    expect(llamadas).toBe(2);
    expect(sesion.renovarTrasRechazo).toHaveBeenCalledTimes(1);
  });

  it('un 401 sin token nuevo no repite la peticion', async () => {
    let llamadas = 0;
    servidor.use(
      http.get(`${BASE}/api/v1/ventas`, () => {
        llamadas++;
        return new HttpResponse(null, { status: 401 });
      }),
    );
    const { response } = await crearClienteApi(fuente(['viejo'], null), { base: BASE }).GET('/api/v1/ventas');
    expect(response.status).toBe(401);
    expect(llamadas).toBe(1);
  });

  it('un 401 dentro de /api/v1/auth/ no renueva', async () => {
    servidor.use(http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 401 })));
    const sesion = fuente(['viejo']);
    const { response } = await crearClienteApi(sesion, { base: BASE }).POST('/api/v1/auth/salir');
    expect(response.status).toBe(401);
    expect(sesion.renovarTrasRechazo).not.toHaveBeenCalled();
  });

  it('un POST con cuerpo se repite con el mismo cuerpo', async () => {
    const cuerpos: unknown[] = [];
    servidor.use(
      http.post(`${BASE}/api/v1/ventas`, async ({ request }) => {
        cuerpos.push(await request.json());
        return cuerpos.length === 1 ? new HttpResponse(null, { status: 401 }) : HttpResponse.json({});
      }),
    );
    const venta = { uuid: '11111111-1111-1111-1111-111111111111', items: [], comprobante: 'BOLETA', pagos: [] };
    const { response } = await crearClienteApi(fuente(['viejo']), { base: BASE }).POST('/api/v1/ventas', {
      body: venta,
    });
    expect(response.status).toBe(200);
    expect(cuerpos).toEqual([venta, venta]);
  });

  it('una peticion sin manejador falla en lugar de salir a la red', async () => {
    // preparar.ts usa onUnhandledFrame: 'error'; sin manejador, fetch debe rechazar.
    const error = await crearClienteApi(fuente(['abc']), { base: BASE })
      .GET('/api/v1/ventas')
      .catch((e: unknown) => e);
    expect(error).toBeInstanceOf(Error);
    expect(String((error as Error).cause)).toContain('[MSW]');
  });
});

describe('leerSiguiente', () => {
  it('lee la cabecera X-Siguiente', () => {
    expect(leerSiguiente(new Response(null, { headers: { 'X-Siguiente': '2026-11-22T10:00:00Z' } }))).toBe(
      '2026-11-22T10:00:00Z',
    );
  });
  it('devuelve null si no esta', () => {
    expect(leerSiguiente(new Response(null))).toBeNull();
  });
});

describe('exigir', () => {
  it('un 422 con ProblemDetail produce ErrorDeApi con el detalle', async () => {
    servidor.use(
      http.get(`${BASE}/api/v1/ventas`, () =>
        HttpResponse.json(
          { title: 'Datos inválidos', status: 422, detail: 'El monto debe ser mayor que cero' },
          { status: 422 },
        ),
      ),
    );
    const resultado = await crearClienteApi(fuente(['abc']), { base: BASE }).GET('/api/v1/ventas');
    const error = await Promise.resolve()
      .then(() => exigir(resultado))
      .catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ErrorDeApi);
    expect(error).toMatchObject({
      estado: 422,
      titulo: 'Datos inválidos',
      detalle: 'El monto debe ser mayor que cero',
    });
  });

  it('un 400 de validación deja los mensajes por campo en `errores`; lo que no es texto se ignora', async () => {
    servidor.use(
      http.get(`${BASE}/api/v1/ventas`, () =>
        HttpResponse.json(
          { title: 'Datos inválidos', status: 400, detail: 'Revisa los campos marcados', errores: { dni: 'El DNI tiene 8 dígitos', raro: 5 } },
          { status: 400 },
        ),
      ),
    );
    const resultado = await crearClienteApi(fuente(['abc']), { base: BASE }).GET('/api/v1/ventas');
    const error = await Promise.resolve()
      .then(() => exigir(resultado))
      .catch((e: unknown) => e);
    expect((error as ErrorDeApi).errores).toEqual({ dni: 'El DNI tiene 8 dígitos' });
  });

  it('sin detalle usa un mensaje generico en espanol', () => {
    const error = (() => {
      try {
        exigir({ error: undefined, response: new Response(null, { status: 500 }) } as never);
      } catch (e) {
        return e;
      }
    })();
    expect(error).toBeInstanceOf(ErrorDeApi);
    expect((error as ErrorDeApi).estado).toBe(500);
    expect((error as ErrorDeApi).detalle).not.toBe('');
  });

  it('devuelve data cuando no hay error', () => {
    expect(exigir({ data: [1], response: new Response(null) } as never)).toEqual([1]);
  });
});
