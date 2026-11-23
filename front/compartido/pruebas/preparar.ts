import '@testing-library/jest-dom/vitest';
import { File as NodeFile } from 'node:buffer';
import { setupServer } from 'msw/node';
import { afterAll, afterEach, beforeAll } from 'vitest';

// Servidor MSW compartido: cada prueba agrega sus manejadores con `servidor.use(...)`.
// En MSW 3 la opción se llama onUnhandledFrame (antes onUnhandledRequest): toda petición sin manejador falla.
export const servidor = setupServer();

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

// jsdom no implementa showModal()/close() de <dialog> ni el cierre con Escape del navegador.
// Polyfill mínimo, solo para pruebas: abre como modal, mueve el foco adentro, y Escape dispara
// `cancel` (cancelable) y, si nadie lo evita, cierra y dispara `close`, como hace un navegador real.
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
  document.addEventListener('keydown', (evento) => {
    if (evento.key !== 'Escape') return;
    const abiertos = document.querySelectorAll<HTMLDialogElement>('dialog[open]');
    const dialogo = abiertos[abiertos.length - 1];
    if (dialogo === undefined) return;
    const cancelado = !dialogo.dispatchEvent(new Event('cancel', { cancelable: true }));
    if (!cancelado) dialogo.close();
  });
}
