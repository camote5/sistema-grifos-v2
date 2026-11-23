import { http, HttpResponse } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import { archivoDePrueba, servidor } from '../pruebas/preparar';
import { crearArchivos, nombreDeDescarga } from './archivos';
import type { FuenteDeToken } from './cliente';
import { ErrorDeApi } from './errores';

const BASE = 'http://api.prueba';

function fuente(renovado: string | null = 'nuevo'): FuenteDeToken & { renovarTrasRechazo: ReturnType<typeof vi.fn> } {
  return { token: async () => 'abc', renovarTrasRechazo: vi.fn(async () => renovado) };
}

describe('nombreDeDescarga', () => {
  it('lee filename entre comillas y sin ellas', () => {
    expect(nombreDeDescarga('attachment; filename="20123456789-2026-11-01-2026-11-30.zip"', 'x')).toBe(
      '20123456789-2026-11-01-2026-11-30.zip',
    );
    expect(nombreDeDescarga('attachment; filename=acta.pdf', 'x')).toBe('acta.pdf');
  });

  it('prefiere filename* codificado en UTF-8 (tildes, raya larga)', () => {
    expect(nombreDeDescarga("attachment; filename*=UTF-8''Acta%20%E2%80%93%20firmada%20%C3%A1.pdf", 'x')).toBe('Acta – firmada á.pdf');
    expect(nombreDeDescarga('attachment; filename="a.pdf"; filename*=UTF-8\'\'b%C3%A9.pdf', 'x')).toBe('bé.pdf');
  });

  it('desescapa las comillas y barras dentro de filename (Spring las escapa)', () => {
    expect(nombreDeDescarga('attachment; filename="acta \\"final\\".pdf"', 'x')).toBe('acta "final".pdf');
    expect(nombreDeDescarga('attachment; filename="a\\\\b.pdf"; size=3', 'x')).toBe('a\\b.pdf');
  });

  it('sin cabecera o ilegible, el nombre de respaldo', () => {
    expect(nombreDeDescarga(null, 'respaldo.zip')).toBe('respaldo.zip');
    expect(nombreDeDescarga('inline', 'respaldo.zip')).toBe('respaldo.zip');
    expect(nombreDeDescarga("attachment; filename*=UTF-8''%E0%A4%A", 'respaldo.zip')).toBe('respaldo.zip');
  });
});

describe('subir (multipart con sesion)', () => {
  it('manda el archivo en la parte «archivo», con token y sin fijar el Content-Type a mano', async () => {
    let visto: { tipo: string | null; auth: string | null; cliente: string | null; cuerpo: string } | undefined;
    servidor.use(
      http.post(`${BASE}/api/v1/clientes/1/pagos/9/documentos`, async ({ request }) => {
        const cuerpo = await request.text();
        visto = {
          tipo: request.headers.get('Content-Type'),
          auth: request.headers.get('Authorization'),
          cliente: request.headers.get('X-Grifo-Cliente'),
          cuerpo,
        };
        return HttpResponse.json({ id: 5 }, { status: 201 });
      }),
    );
    const archivo = archivoDePrueba('acta.pdf', 'hola');
    const respuesta = await crearArchivos(fuente(), { base: BASE }).subir<{ id: number }>('/api/v1/clientes/1/pagos/9/documentos', archivo);
    expect(respuesta.id).toBe(5);
    expect(visto?.tipo).toMatch(/^multipart\/form-data; boundary=/);
    expect(visto?.auth).toBe('Bearer abc');
    expect(visto?.cliente).toBe('navegador');
    expect(visto?.cuerpo).toContain('name="archivo"; filename="acta.pdf"');
    expect(visto?.cuerpo).toContain('hola');
  });

  it('ante un 401 renueva una vez y repite con el archivo intacto', async () => {
    const vistos: Array<{ auth: string | null; trae: boolean }> = [];
    servidor.use(
      http.post(`${BASE}/api/v1/x`, async ({ request }) => {
        vistos.push({ auth: request.headers.get('Authorization'), trae: (await request.text()).includes('abcd') });
        return vistos.length === 1 ? new HttpResponse(null, { status: 401 }) : HttpResponse.json({ id: 1 }, { status: 201 });
      }),
    );
    const sesion = fuente('nuevo');
    await crearArchivos(sesion, { base: BASE }).subir('/api/v1/x', archivoDePrueba('a.png', 'abcd', 'image/png'));
    expect(sesion.renovarTrasRechazo).toHaveBeenCalledTimes(1);
    expect(vistos).toEqual([
      { auth: 'Bearer abc', trae: true },
      { auth: 'Bearer nuevo', trae: true },
    ]);
  });

  it('un rechazo de la API llega como ErrorDeApi con su detalle', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/x`, () =>
        HttpResponse.json({ title: 'Unprocessable', detail: 'Solo se adjuntan PDF, JPG o PNG de hasta 5 MB' }, { status: 422 }),
      ),
    );
    const fallo = await crearArchivos(fuente(), { base: BASE })
      .subir('/api/v1/x', archivoDePrueba('a.pdf', 'x'))
      .catch((e: unknown) => e);
    expect(fallo).toBeInstanceOf(ErrorDeApi);
    expect((fallo as ErrorDeApi).estado).toBe(422);
    expect((fallo as ErrorDeApi).detalle).toBe('Solo se adjuntan PDF, JPG o PNG de hasta 5 MB');
  });
});

describe('descargar (Blob con sesion)', () => {
  it('devuelve el Blob y el nombre de Content-Disposition', async () => {
    servidor.use(
      http.get(`${BASE}/api/v1/clientes/1/comprobantes/descarga`, ({ request }) => {
        expect(request.headers.get('Authorization')).toBe('Bearer abc');
        return new HttpResponse('zip!', {
          headers: { 'Content-Type': 'application/zip', 'Content-Disposition': 'attachment; filename="20123-a.zip"' },
        });
      }),
    );
    const { blob, nombre } = await crearArchivos(fuente(), { base: BASE }).descargar(
      '/api/v1/clientes/1/comprobantes/descarga?desde=2026-11-01&hasta=2026-11-30',
      'respaldo.zip',
    );
    expect(nombre).toBe('20123-a.zip');
    expect(await blob.text()).toBe('zip!');
  });

  it('un error de la API (JSON) lanza ErrorDeApi, no entrega un archivo', async () => {
    servidor.use(
      http.get(`${BASE}/api/v1/y`, () => HttpResponse.json({ title: 'No encontrado', detail: 'No hay comprobantes en ese rango' }, { status: 404 })),
    );
    const fallo = await crearArchivos(fuente(), { base: BASE })
      .descargar('/api/v1/y', 'r.zip')
      .catch((e: unknown) => e);
    expect(fallo).toBeInstanceOf(ErrorDeApi);
    expect((fallo as ErrorDeApi).detalle).toBe('No hay comprobantes en ese rango');
  });
});
