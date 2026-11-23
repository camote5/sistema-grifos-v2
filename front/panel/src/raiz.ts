import { crearGestorDeSesion } from '@grifo/compartido/sesion';
import { QueryClient } from '@tanstack/react-query';
import { createBrowserRouter } from 'react-router';
import { iniciarClienteApi } from './consultas/cliente';
import { crearRutas } from './rutas';

type OpcionesDeRaiz = {
  /** Prefijo de la API; vacío en el navegador (mismo origen). Las pruebas pasan una URL absoluta. */
  base?: string;
  /** Las pruebas pasan un enrutador de memoria; en producción se crea el del navegador. */
  enrutador?: ReturnType<typeof createBrowserRouter>;
};

/**
 * Crea una sola vez la sesión, el cliente de la API, las consultas y el enrutador. Se llama fuera del
 * render (main.tsx): un inicializador de React se ejecuta dos veces en StrictMode y dejaría el cliente
 * unido a un gestor descartado.
 */
export function crearRaiz({ base = '', enrutador }: OpcionesDeRaiz = {}) {
  const gestor = crearGestorDeSesion({ base, rolesPermitidos: ['ADMIN', 'DUENO'] });
  iniciarClienteApi(gestor, base);
  const consultas = new QueryClient({
    defaultOptions: { queries: { retry: 1, refetchOnWindowFocus: true, staleTime: 10_000 } },
  });
  // La caché es de la sesión que la llenó: al terminar o cambiar de usuario se vacía (un DUENO que entra
  // tras un ADMIN en la misma pestaña no debe ver sus datos).
  let usuarioActivo: number | undefined;
  gestor.suscribir(() => {
    const estado = gestor.estado();
    const nuevo = estado.tipo === 'activa' ? estado.usuario.id : undefined;
    if (nuevo !== usuarioActivo) consultas.clear();
    usuarioActivo = nuevo;
  });
  return { gestor, consultas, rutas: enrutador ?? createBrowserRouter(crearRutas()) };
}

export type Raiz = ReturnType<typeof crearRaiz>;
