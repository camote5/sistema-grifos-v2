import { use, useSyncExternalStore } from 'react';
import { ContextoDeSesion } from './SesionProvider';
import type { GestorDeSesion, EstadoDeSesion } from './gestor';

/** Estado de la sesión y sus acciones; el snapshot solo cambia cuando cambia la sesión. */
export function useSesion(): {
  estado: EstadoDeSesion;
  iniciar: GestorDeSesion['iniciar'];
  iniciarConPin: GestorDeSesion['iniciarConPin'];
  confirmarAprobacion: GestorDeSesion['confirmarAprobacion'];
  salir: GestorDeSesion['salir'];
  restaurar: GestorDeSesion['restaurar'];
} {
  const gestor = use(ContextoDeSesion);
  if (!gestor) throw new Error('useSesion debe usarse dentro de <SesionProvider>');
  const estado = useSyncExternalStore(gestor.suscribir, gestor.estado, gestor.estado);
  return {
    estado,
    iniciar: gestor.iniciar,
    iniciarConPin: gestor.iniciarConPin,
    confirmarAprobacion: gestor.confirmarAprobacion,
    salir: gestor.salir,
    restaurar: gestor.restaurar,
  };
}
