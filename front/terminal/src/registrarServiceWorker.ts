/** Lo que decide si se registra el service worker. */
type Entorno = { produccion: boolean; contextoSeguro: boolean; tieneServiceWorker: boolean };

/** Solo en producción (en desarrollo estorba al recargar), en contexto seguro (HTTPS o localhost) y si el navegador lo tiene. */
export function puedeRegistrar({ produccion, contextoSeguro, tieneServiceWorker }: Entorno): boolean {
  return produccion && contextoSeguro && tieneServiceWorker;
}

/** De lo que la página ya cargó, los archivos de `/assets/` de su propio origen (los que el service worker guarda). */
export function urlsDeLaAplicacion(cargados: string[], origen: string): string[] {
  return cargados.filter((url) => url.startsWith(`${origen}/assets/`));
}

/**
 * Registra `/sw.js` (módulo) cuando la página terminó de cargar y le pasa lo que ya cargó, para que la primera vez
 * sin red también abra. Un fallo al registrar no afecta a la terminal: solo no abre al instante.
 */
export function registrarServiceWorker(): void {
  if (!puedeRegistrar({ produccion: import.meta.env.PROD, contextoSeguro: window.isSecureContext, tieneServiceWorker: 'serviceWorker' in navigator })) return;
  window.addEventListener('load', () => {
    void navigator.serviceWorker
      .register('/sw.js', { type: 'module' })
      .then(() => navigator.serviceWorker.ready)
      .then((registro) => {
        const cargados = performance.getEntriesByType('resource').map((entrada) => entrada.name);
        registro.active?.postMessage({ tipo: 'guardar', urls: urlsDeLaAplicacion(cargados, window.location.origin) });
      })
      .catch(() => undefined);
  });
}
