import '@testing-library/jest-dom/vitest';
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
);

beforeAll(() => servidor.listen({ onUnhandledFrame: 'error' }));
afterEach(() => {
  servidor.resetHandlers();
});
afterAll(() => servidor.close());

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
