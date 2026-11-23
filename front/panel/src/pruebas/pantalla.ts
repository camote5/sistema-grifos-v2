import { vi } from 'vitest';

/** jsdom no tiene matchMedia: se finge una pantalla ancha (menú en línea) o angosta (menú desplegable). */
export function fingirPantalla(ancha: boolean) {
  vi.stubGlobal('matchMedia', (consulta: string) => ({
    matches: ancha,
    media: consulta,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
}
