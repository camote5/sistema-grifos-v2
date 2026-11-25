import { exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type VentaDeCaja = components['schemas']['VentaResponse'];

/** Cuántas ventas del turno se muestran. */
export const VENTAS_A_MOSTRAR = 10;

/** Las últimas ventas de una caja, las más nuevas primero (`GET /ventas?cajaId=&limite=10`). */
export function useVentasDeCaja(cajaId: number | undefined) {
  return useQuery({
    queryKey: ['terminal', 'ventas', cajaId],
    queryFn: async ({ signal }) =>
      exigir(await clienteApi().GET('/api/v1/ventas', { params: { query: { cajaId: cajaId!, limite: VENTAS_A_MOSTRAR } }, signal })),
    enabled: cajaId !== undefined,
  });
}
