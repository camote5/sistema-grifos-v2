import '@testing-library/jest-dom/vitest';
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
