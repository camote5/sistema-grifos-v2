import type { RouteObject } from 'react-router';

/** Cada pantalla se carga en su propio fragmento (`lazy`). Función, no constante, para que las pruebas usen un enrutador de memoria. */
export function crearRutas(): RouteObject[] {
  return [
    {
      path: '/activar',
      lazy: async () => ({ Component: (await import('./pantallas/activacion/Activacion')).Activacion }),
    },
    {
      path: '/',
      lazy: async () => ({ Component: (await import('./pantallas/ingreso/Ingreso')).Ingreso }),
    },
    {
      path: '/espera',
      lazy: async () => ({ Component: (await import('./pantallas/espera/Espera')).Espera }),
    },
    {
      path: '/venta',
      lazy: async () => ({ Component: (await import('./pantallas/venta/Venta')).Venta }),
    },
  ];
}
