import '@testing-library/jest-dom/vitest';
import { File as NodeFile } from 'node:buffer';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { afterAll, afterEach, beforeAll } from 'vitest';

// Servidor MSW compartido: cada prueba agrega sus manejadores con `servidor.use(...)`.
// En MSW 3 la opción se llama onUnhandledFrame (antes onUnhandledRequest): toda petición sin manejador falla.
// Por defecto no hay solicitudes pendientes: el menú del administrador consulta su contador en cada pantalla.
// Una prueba que las necesita las reemplaza con `servidor.use(...)`.
export const servidor = setupServer(
  http.get('http://api.prueba/api/v1/terminales/solicitudes', () => HttpResponse.json([])),
  http.get('http://api.prueba/api/v1/terminales/activaciones', () => HttpResponse.json([])),
  // El menú pide al asistente que revise sus avisos en cada pantalla: por defecto no hay ninguno.
  http.post('http://api.prueba/api/v1/asistente/avisos/revisar', () => HttpResponse.json({ nuevos: [], sinLeer: 0 })),
  http.post('http://api.prueba/api/v1/asistente/avisos/leidos', () => HttpResponse.json({ sinLeer: 0 })),
  // Por defecto el asistente no tiene la respuesta en dos tiempos (como uno sin actualizar): el chat pregunta como siempre.
  http.post('http://api.prueba/api/v1/asistente/preguntar/progresivo', () => new HttpResponse(null, { status: 404 })),
  // El chat de PetroIA pide los pendientes al abrirse y cada 60 s: por defecto no hay ninguno.
  http.get('http://api.prueba/api/v1/asistente/pendientes', () => HttpResponse.json({ pendientes: [], total: 0 })),
  // La burbuja de PetroIA pide las novedades al entrar y cada 20 s: por defecto no hay ninguna.
  http.post('http://api.prueba/api/v1/asistente/novedades/revisar', () => HttpResponse.json({ nuevos: [], sinLeer: 0 })),
);

beforeAll(() => servidor.listen({ onUnhandledFrame: 'error' }));
afterEach(() => {
  servidor.resetHandlers();
});
afterAll(() => servidor.close());

// jsdom reemplaza `FormData` por una clase que el `fetch` de Node no reconoce (una subida falla con «body
// length does not match content-length»): para probar subidas, `new FormData()` sin argumentos da la de Node,
// que solo acepta `File` de Node (`archivoDePrueba`); `new FormData(formulario)` (lo usa React al enviar un
// formulario) sigue siendo la de jsdom. El servidor de MSW no puede leer el multipart con `formData()` bajo
// jsdom: las pruebas leen el cuerpo como texto. En un navegador real nada de esto hace falta.
const formDataDeNode = (await new Response('a=1', { headers: { 'content-type': 'application/x-www-form-urlencoded' } }).formData()).constructor;
globalThis.FormData = new Proxy(globalThis.FormData, {
  construct: (jsdom, argumentos) => (argumentos.length === 0 ? new (formDataDeNode as typeof FormData)() : Reflect.construct(jsdom, argumentos)),
});

/** Un archivo para subir en las pruebas: `File` de Node con `tamano` bytes (por defecto, los del texto). */
export function archivoDePrueba(nombre: string, contenido = 'contenido', tipo = 'application/pdf', tamano?: number): File {
  const datos = tamano === undefined ? contenido : contenido.padEnd(tamano, ' ');
  return new NodeFile([datos], nombre, { type: tipo }) as unknown as File;
}

// jsdom no implementa showModal()/close() de <dialog> ni el cierre con Escape: mismo polyfill mínimo
// que `compartido/pruebas/preparar.ts`, solo para las pruebas del panel que abren un diálogo.
if (typeof HTMLDialogElement.prototype.showModal !== 'function') {
  HTMLDialogElement.prototype.showModal = function showModal(this: HTMLDialogElement) {
    this.setAttribute('open', '');
    this.querySelector<HTMLElement>('[autofocus], button, input, select, textarea, a[href]')?.focus();
  };
  HTMLDialogElement.prototype.close = function close(this: HTMLDialogElement) {
    if (!this.hasAttribute('open')) return;
    this.removeAttribute('open');
    this.dispatchEvent(new Event('close'));
  };
}
