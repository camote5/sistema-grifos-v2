import { crearGestorDeSesion } from '@grifo/compartido/sesion';
import { QueryClient } from '@tanstack/react-query';
import { createBrowserRouter } from 'react-router';
import { iniciarClienteApi } from './consultas/cliente';
import { crearRutas } from './rutas';

const DEL_EQUIPO = ['equipo', 'operadores'];

type OpcionesDeRaiz = {
  /** Prefijo de la API; vacío en el navegador (mismo origen). Las pruebas pasan una URL absoluta. */
  base?: string;
  /** Las pruebas pasan un enrutador de memoria; en producción se crea el del navegador. */
  enrutador?: ReturnType<typeof createBrowserRouter>;
};

/**
 * Crea una sola vez la sesión, el cliente de la API, las consultas y el enrutador. Se llama fuera del
 * render (main.tsx): un inicializador de React se ejecuta dos veces en StrictMode. La conexión en vivo
 * (`EnVivoProvider`) la monta el marco de las pantallas con sesión, porque pide su ticket con el token.
 */
export function crearRaiz({ base = '', enrutador }: OpcionesDeRaiz = {}) {
  const gestor = crearGestorDeSesion({
    base,
    rolesPermitidos: ['OPERADOR'],
    // Una recarga sin red no deja al operador fuera con su cuenta ocupada: la sesión se recupera sola (4.14).
    reintentarRestauracion: true,
    avisoRolNoPermitido: 'Esta terminal es solo para operadores; el administrador entra desde el panel',
  });
  iniciarClienteApi(gestor, base);
  const consultas = new QueryClient({
    defaultOptions: { queries: { retry: false, refetchOnWindowFocus: true, staleTime: 10_000 } },
  });
  // La caché es de la sesión que la llenó: al terminar o cambiar de operador se vacía (el panel, la caja, las
  // ventas), salvo los datos del equipo, que no son de nadie (código, isla, turno) y la pantalla de ingreso los
  // necesita sin sesión.
  let usuarioActivo: number | undefined;
  gestor.suscribir(() => {
    const estado = gestor.estado();
    const nuevo = estado.tipo === 'activa' ? estado.usuario.id : undefined;
    if (nuevo !== usuarioActivo) {
      consultas.removeQueries({ predicate: (consulta) => !DEL_EQUIPO.includes(String(consulta.queryKey[1])) });
    }
    usuarioActivo = nuevo;
  });
  return { gestor, consultas, rutas: enrutador ?? createBrowserRouter(crearRutas()) };
}

export type Raiz = ReturnType<typeof crearRaiz>;
