import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type ProgramacionDeTrabajador = components['schemas']['ProgramacionDeTrabajador'];
export type DiaProgramado = components['schemas']['DiaProgramado'];

/** La programación de los operadores de un rango de fechas (una semana, o los próximos 7 días de la ficha). */
export function useProgramacion(desde: string, hasta: string) {
  return useQuery({
    queryKey: claves.programacion.semana(desde, hasta),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/programacion', { params: { query: { desde, hasta } } })),
    retry: (intentos, error) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1,
  });
}
