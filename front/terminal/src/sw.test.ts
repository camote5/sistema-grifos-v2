import { describe, expect, it, vi } from 'vitest';
import { NOMBRE_DE_CACHE, decidirRuta, esDeCacheViejo, responder } from '../public/sw.js';

const ORIGEN = 'https://terminal.grifo.pe';
const pedido = (ruta: string, extra: { metodo?: string; modo?: string } = {}) => ({
  url: `${ORIGEN}${ruta}`,
  metodo: extra.metodo ?? 'GET',
  modo: extra.modo ?? 'no-cors',
  origenPropio: ORIGEN,
});

describe('decidirRuta', () => {
  it('la navegación va primero a la red (para no quedar con una versión vieja)', () => {
    expect(decidirRuta(pedido('/venta', { modo: 'navigate' }))).toBe('red-primero');
    expect(decidirRuta(pedido('/', { modo: 'navigate' }))).toBe('red-primero');
  });

  it('los archivos con hash de /assets/ van primero al caché', () => {
    expect(decidirRuta(pedido('/assets/index-abc123.js'))).toBe('cache-primero');
    expect(decidirRuta(pedido('/assets/inter-latin-wght-normal-xyz.woff2'))).toBe('cache-primero');
  });

  it('nada de /api/ (ni siquiera una navegación) ni de la sesión', () => {
    expect(decidirRuta(pedido('/api/v1/terminales/actual'))).toBe('ignorar');
    expect(decidirRuta(pedido('/api/v1/eventos?ticket=x'))).toBe('ignorar');
    expect(decidirRuta(pedido('/api/v1/auth/renovar-sesion', { metodo: 'POST' }))).toBe('ignorar');
    expect(decidirRuta(pedido('/api/v1/x', { modo: 'navigate' }))).toBe('ignorar');
  });

  it('nada de otro origen, de otros métodos ni de /version.json y /sw.js', () => {
    expect(decidirRuta({ ...pedido('/assets/a.js'), url: 'https://cdn.otro.com/assets/a.js' })).toBe('ignorar');
    expect(decidirRuta(pedido('/assets/a.js', { metodo: 'POST' }))).toBe('ignorar');
    expect(decidirRuta(pedido('/version.json'))).toBe('ignorar');
    expect(decidirRuta(pedido('/sw.js'))).toBe('ignorar');
  });
});

/** Un caché y una red de mentira. */
function entorno(opciones: { red?: () => Promise<Response>; guardado?: Record<string, Response> } = {}) {
  const guardado = new Map(Object.entries(opciones.guardado ?? {}));
  const cache = {
    match: vi.fn(async (clave: string) => guardado.get(clave)?.clone()),
    put: vi.fn(async (clave: string, respuesta: Response) => {
      guardado.set(clave, respuesta);
    }),
  };
  const red = vi.fn(opciones.red ?? (async () => new Response('red', { status: 200, headers: { 'Content-Type': 'text/html' } })));
  return { cache, red, guardado, deps: { red, abrirCache: async () => cache } };
}

describe('responder', () => {
  it('navegación con red: devuelve lo de la red (la versión nueva) y guarda el index.html', async () => {
    const e = entorno({ guardado: { '/index.html': new Response('versión vieja') } });
    const respuesta = await responder('red-primero', { url: `${ORIGEN}/venta` }, e.deps);
    expect(await respuesta.text()).toBe('red');
    expect(e.cache.put).toHaveBeenCalledWith('/index.html', expect.any(Response));
    expect(await e.guardado.get('/index.html')!.text()).toBe('red');
  });

  it('navegación sin red: el index.html guardado', async () => {
    const e = entorno({ red: () => Promise.reject(new TypeError('Failed to fetch')), guardado: { '/index.html': new Response('guardado') } });
    const respuesta = await responder('red-primero', { url: `${ORIGEN}/venta` }, e.deps);
    expect(await respuesta.text()).toBe('guardado');
  });

  it('navegación sin red y sin nada guardado: el error de la red, no una respuesta inventada', async () => {
    const e = entorno({ red: () => Promise.reject(new TypeError('Failed to fetch')) });
    await expect(responder('red-primero', { url: `${ORIGEN}/venta` }, e.deps)).rejects.toThrow('Failed to fetch');
  });

  it('un error 5xx de la navegación con algo guardado usa lo guardado; uno 404 sin nada, lo que dio la red', async () => {
    const con = entorno({ red: async () => new Response('caído', { status: 502 }), guardado: { '/index.html': new Response('guardado') } });
    expect(await (await responder('red-primero', { url: `${ORIGEN}/` }, con.deps)).text()).toBe('guardado');
    expect(con.cache.put).not.toHaveBeenCalled();
    const sin = entorno({ red: async () => new Response('caído', { status: 502 }) });
    expect((await responder('red-primero', { url: `${ORIGEN}/` }, sin.deps)).status).toBe(502);
  });

  it('un archivo con hash guardado no vuelve a pedirse a la red', async () => {
    const e = entorno({ guardado: { [`${ORIGEN}/assets/a-1.js`]: new Response('js') } });
    const respuesta = await responder('cache-primero', { url: `${ORIGEN}/assets/a-1.js` }, e.deps);
    expect(await respuesta.text()).toBe('js');
    expect(e.red).not.toHaveBeenCalled();
  });

  it('un archivo con hash que no está se pide y se guarda; un error no se guarda', async () => {
    const e = entorno({ red: async () => new Response('js', { status: 200 }) });
    await responder('cache-primero', { url: `${ORIGEN}/assets/b-2.js` }, e.deps);
    expect(e.cache.put).toHaveBeenCalledWith(`${ORIGEN}/assets/b-2.js`, expect.any(Response));
    const mal = entorno({ red: async () => new Response('no', { status: 404 }) });
    await responder('cache-primero', { url: `${ORIGEN}/assets/c-3.js` }, mal.deps);
    expect(mal.cache.put).not.toHaveBeenCalled();
  });
});

describe('versión por nombre de caché', () => {
  it('borra los cachés viejos de la terminal y deja el actual y los ajenos', () => {
    expect(esDeCacheViejo(NOMBRE_DE_CACHE)).toBe(false);
    expect(esDeCacheViejo('grifo-terminal-v0')).toBe(true);
    expect(esDeCacheViejo('otra-aplicacion')).toBe(false);
  });
});

describe('arreglos de la revisión (M1, M2)', () => {
  it('M1: una navegación cuya respuesta no es HTML (por ejemplo /version.json) se devuelve pero no reemplaza la aplicación guardada', async () => {
    const e = entorno({
      red: async () => new Response('{"version":"x"}', { status: 200, headers: { 'Content-Type': 'application/json' } }),
      guardado: { '/index.html': new Response('guardado') },
    });
    const respuesta = await responder('red-primero', { url: `${ORIGEN}/version.json` }, e.deps);
    expect(await respuesta.text()).toBe('{"version":"x"}');
    expect(e.cache.put).not.toHaveBeenCalled();
  });

  it('M2: el nombre del caché lleva la versión de la compilación y un caché de otra versión es viejo', () => {
    expect(NOMBRE_DE_CACHE).toMatch(/^grifo-terminal-.+/);
    expect(esDeCacheViejo('grifo-terminal-otra-compilacion')).toBe(true);
  });
});
