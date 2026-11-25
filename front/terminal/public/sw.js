// Service worker de la terminal de playa (módulo: se registra con { type: 'module' }).
//
// Guarda SOLO la aplicación (el index.html y los archivos con hash de /assets/) para que la terminal abra al
// instante y, sin red, muestre su estado en vez de la página de error del navegador. Nunca toca /api/ (ni las
// respuestas con datos de la sesión) ni nada de otro origen. El catálogo de combustibles no se guarda: viene en la
// respuesta del panel, que lleva datos de la sesión, y vender exige al servidor de todos modos.
//
// Las decisiones son funciones puras (`decidirRuta`, `responder`) para probarlas sin un navegador.

const PREFIJO_DE_CACHE = 'grifo-terminal-';
/** La versión de la compilación va en el nombre: al instalarse la nueva, `activate` borra los cachés de las anteriores. */
const VERSION = '__VERSION_DE_LA_COMPILACION__'; // `vite build` la reemplaza (vite.config.ts): un caché por compilación
export const NOMBRE_DE_CACHE = `${PREFIJO_DE_CACHE}${VERSION}`;
const ENTRADA = '/index.html';

/**
 * Qué hacer con una petición: `ignorar` (la resuelve el navegador, sin pasar por aquí), `red-primero` (navegación:
 * siempre se pide el index.html a la red, así una versión nueva desplegada se toma de inmediato; el guardado solo
 * sirve sin red) o `cache-primero` (archivos con hash en el nombre: nunca cambian).
 */
export function decidirRuta({ url, metodo, modo, origenPropio }) {
  if (metodo !== 'GET') return 'ignorar';
  const direccion = new URL(url);
  if (direccion.origin !== origenPropio) return 'ignorar';
  if (direccion.pathname.startsWith('/api/')) return 'ignorar';
  if (modo === 'navigate') return 'red-primero';
  if (direccion.pathname.startsWith('/assets/')) return 'cache-primero';
  return 'ignorar';
}

/** Un caché de la terminal que no es el actual (de una versión anterior). */
export function esDeCacheViejo(nombre) {
  return nombre.startsWith(PREFIJO_DE_CACHE) && nombre !== NOMBRE_DE_CACHE;
}

/**
 * Resuelve la petición según la estrategia. `deps.red` es `fetch` y `deps.abrirCache` abre el caché actual; así se
 * prueba con un caché y una red de mentira.
 */
export async function responder(estrategia, peticion, deps) {
  const cache = await deps.abrirCache();
  if (estrategia === 'cache-primero') {
    const guardada = await cache.match(peticion.url);
    if (guardada) return guardada;
    const respuesta = await deps.red(peticion);
    if (respuesta.ok) await cache.put(peticion.url, respuesta.clone());
    return respuesta;
  }
  // red-primero (navegación): toda ruta de la terminal es el mismo index.html.
  try {
    const respuesta = await deps.red(peticion);
    if (respuesta.ok) {
      // Solo una página HTML reemplaza la aplicación guardada (no un /version.json ni un JS abierto en la pestaña).
      if ((respuesta.headers.get('Content-Type') ?? '').includes('text/html')) await cache.put(ENTRADA, respuesta.clone());
      return respuesta;
    }
    // Un error del servidor con la aplicación guardada: se abre la guardada; sin ella, lo que respondió la red.
    return (await cache.match(ENTRADA)) ?? respuesta;
  } catch (error) {
    const guardada = await cache.match(ENTRADA);
    if (guardada) return guardada;
    throw error;
  }
}

/* ---- Solo dentro del service worker (en las pruebas este archivo se importa sin registrar nada) ---- */
if (typeof ServiceWorkerGlobalScope !== 'undefined' && self instanceof ServiceWorkerGlobalScope) {
  const abrirCache = () => caches.open(NOMBRE_DE_CACHE);

  self.addEventListener('install', (evento) => {
    // Deja guardada la entrada y lo que ella pide, para que la primera vez sin red ya abra.
    evento.waitUntil(
      (async () => {
        const cache = await abrirCache();
        const respuesta = await fetch(ENTRADA, { cache: 'reload' });
        if (!respuesta.ok) return;
        await cache.put(ENTRADA, respuesta.clone());
        const html = await respuesta.text();
        const archivos = [...new Set([...html.matchAll(/(?:src|href)="(\/assets\/[^"]+)"/g)].map((m) => m[1]))];
        await Promise.all(archivos.map((ruta) => cache.add(ruta).catch(() => undefined)));
      })().catch(() => undefined),
    );
    self.skipWaiting();
  });

  self.addEventListener('activate', (evento) => {
    evento.waitUntil(
      (async () => {
        for (const nombre of await caches.keys()) if (esDeCacheViejo(nombre)) await caches.delete(nombre);
        await self.clients.claim();
      })(),
    );
  });

  self.addEventListener('fetch', (evento) => {
    const { url, method, mode } = evento.request;
    const estrategia = decidirRuta({ url, metodo: method, modo: mode, origenPropio: self.location.origin });
    if (estrategia === 'ignorar') return;
    evento.respondWith(responder(estrategia, evento.request, { red: (peticion) => fetch(peticion), abrirCache }));
  });

  // La página manda los archivos de /assets/ que ya cargó (por ejemplo, el de la pantalla actual, que no pasó por
  // aquí porque este worker aún no la controlaba): se guardan con la misma regla de /assets/.
  self.addEventListener('message', (evento) => {
    if (evento.data?.tipo !== 'guardar' || !Array.isArray(evento.data.urls)) return;
    evento.waitUntil(
      (async () => {
        const cache = await abrirCache();
        for (const url of evento.data.urls) {
          if (typeof url !== 'string') continue;
          const ruta = decidirRuta({ url, metodo: 'GET', modo: 'no-cors', origenPropio: self.location.origin });
          if (ruta !== 'cache-primero' || (await cache.match(url))) continue;
          await cache.add(url).catch(() => undefined);
        }
      })(),
    );
  });
}
