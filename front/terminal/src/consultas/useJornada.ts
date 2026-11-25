import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useMutation, useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type Jornada = components['schemas']['JornadaResponse'];

/** Cada cuánto se vuelve a pedir la jornada (el contador corre solo entre una y otra). */
export const REFRESCO_DE_JORNADA_MS = 5 * 60_000;

/**
 * La jornada abierta del operador (`GET /jornadas/actual`). Un 404 es «sin jornada» (por ejemplo un administrador):
 * el dato es `null` y la cabecera no muestra la barra. Se vuelve a pedir cada 5 minutos.
 */
export function useJornada() {
  return useQuery({
    queryKey: ['terminal', 'jornada'],
    queryFn: async (): Promise<Jornada | null> => {
      try {
        return exigir(await clienteApi().GET('/api/v1/jornadas/actual'));
      } catch (error) {
        if (error instanceof ErrorDeApi && error.estado === 404) return null;
        throw error;
      }
    },
    refetchInterval: REFRESCO_DE_JORNADA_MS,
  });
}

/** «Cerrar turno»: `POST /jornadas/actual/cierre`; devuelve la jornada cerrada con sus minutos trabajados. */
export function useCerrarTurno() {
  return useMutation({
    mutationFn: async () => exigir(await clienteApi().POST('/api/v1/jornadas/actual/cierre')),
  });
}
