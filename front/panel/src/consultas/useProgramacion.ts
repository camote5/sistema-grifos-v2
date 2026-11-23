import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery, useQueryClient } from '@tanstack/react-query';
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

export type Turno = components['schemas']['TurnoResponse'];

/** Los turnos de la cuadrícula (Mañana, Tarde y Noche en la V1). */
export function useTurnos() {
  return useQuery({
    queryKey: claves.programacion.turnos(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/programacion/turnos')),
    retry: (intentos, error) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1,
  });
}

/** Una celda cambiada de la cuadrícula; `turnoId` vacío es descanso. */
export type CambioDeTurno = { trabajadorId: number; fecha: string; turnoId?: number };

/**
 * Escribe la programación. La API cambia una celda por petición (`PUT /programacion` con trabajador, fecha y
 * turno), así que «Guardar» manda una por cada celda cambiada; el motivo (días pasados) viaja en cada una.
 * `refrescar` vuelve a pedir la programación y las horas del personal (los días programados cuentan) y
 * espera a que lleguen; `copiarSemana` lo hace por sí sola, con éxito o con error.
 */
export function useAccionesDeProgramacion() {
  const cliente = useQueryClient();
  const refrescar = () =>
    Promise.all([
      cliente.invalidateQueries({ queryKey: claves.programacion.todo() }),
      cliente.invalidateQueries({ queryKey: claves.personal.todo() }),
    ]).then(() => undefined);
  return {
    refrescar,
    programar: async (cambio: CambioDeTurno, motivo?: string) =>
      exigir(
        await clienteApi().PUT('/api/v1/programacion', {
          body: { ...cambio, ...(motivo !== undefined && motivo !== '' && { motivo }) },
        }),
      ),
    copiarSemana: async (lunes: string) => {
      try {
        return exigir(await clienteApi().POST('/api/v1/programacion/copiar-semana', { body: { desde: lunes } }));
      } finally {
        void refrescar();
      }
    },
  };
}
