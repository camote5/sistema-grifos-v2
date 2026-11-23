import { use, useSyncExternalStore } from 'react';
import { ContextoDeSesion } from './SesionProvider';
import type { EstadoDeSesion } from './gestor';

/** Estado de la sesión y sus dos acciones; el snapshot solo cambia cuando cambia la sesión. */
export function useSesion(): {
  estado: EstadoDeSesion;
  iniciar: (usuario: string, clave: string) => Promise<void>;
  salir: (aviso?: string) => Promise<void>;
} {
  const gestor = use(ContextoDeSesion);
  if (!gestor) throw new Error('useSesion debe usarse dentro de <SesionProvider>');
  const estado = useSyncExternalStore(gestor.suscribir, gestor.estado, gestor.estado);
  return { estado, iniciar: gestor.iniciar, salir: gestor.salir };
}
