import { claves, exigir } from '@grifo/compartido/api';
import type { components, FiltrosCajas } from '@grifo/compartido/api';
import { useEnVivo, useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type Caja = components['schemas']['CajaResponse'];

/**
 * Cajas por estado (y fecha en las cerradas). Se vuelve a pedir ante los eventos `caja` y `venta` (a lo
 * más una vez cada 5 s) y, mientras no hay conexión en vivo, cada 30 s. `habilitada` espera a que se
 * conozca la estación para no pedir dos veces.
 */
export function useCajas(filtros: FiltrosCajas, habilitada: boolean) {
  const consulta = useQuery({
    queryKey: claves.cajas.lista(filtros),
    queryFn: async () =>
      exigir(
        await clienteApi().GET('/api/v1/cajas', {
          params: {
            query: {
              estado: filtros.estado,
              ...(filtros.fecha !== undefined && { fecha: filtros.fecha }),
              ...(filtros.estacionId !== undefined && { estacionId: filtros.estacionId }),
            },
          },
        }),
      ),
    enabled: habilitada,
    refetchInterval: useIntervaloDeRespaldo(),
  });
  const todo = claves.cajas.todo();
  useEnVivo({ caja: [todo], venta: [todo] }, { cadaMs: 5000 });
  return consulta;
}
