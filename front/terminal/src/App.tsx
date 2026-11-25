import { SesionProvider } from '@grifo/compartido/sesion';
import { QueryClientProvider } from '@tanstack/react-query';
import { useEffect, useRef } from 'react';
import { RouterProvider } from 'react-router';
import type { Raiz } from './raiz';

export function App({ raiz }: { raiz: Raiz }) {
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
