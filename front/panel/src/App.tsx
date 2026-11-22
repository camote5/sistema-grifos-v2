import { crearGestorDeSesion, SesionProvider } from '@grifo/compartido/sesion';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { createBrowserRouter, RouterProvider } from 'react-router';
import { iniciarClienteApi } from './consultas/cliente';
import { crearRutas } from './rutas';

type AppProps = {
  /** Prefijo de la API; vacío en el navegador (mismo origen). Las pruebas pasan una URL absoluta. */
  base?: string;
  /** Las pruebas pasan un enrutador de memoria; en producción se crea el del navegador. */
  enrutador?: ReturnType<typeof createBrowserRouter>;
};

export function App({ base = '', enrutador }: AppProps) {
  const [raiz] = useState(() => {
    const gestor = crearGestorDeSesion({ base, rolesPermitidos: ['ADMIN', 'DUENO'] });
    iniciarClienteApi(gestor, base);
    const consultas = new QueryClient({
      defaultOptions: { queries: { retry: 1, refetchOnWindowFocus: true, staleTime: 10_000 } },
    });
    return { gestor, consultas, rutas: enrutador ?? createBrowserRouter(crearRutas()) };
  });

  // Una sola restauración al arrancar (StrictMode repite los efectos: dos renovaciones con la misma cookie serían robo).
  const restaurada = useRef(false);
  useEffect(() => {
    if (restaurada.current) return;
    restaurada.current = true;
    void raiz.gestor.restaurar();
  }, [raiz.gestor]);

  return (
    <SesionProvider gestor={raiz.gestor}>
      <QueryClientProvider client={raiz.consultas}>
        <RouterProvider router={raiz.rutas} />
      </QueryClientProvider>
    </SesionProvider>
  );
}
