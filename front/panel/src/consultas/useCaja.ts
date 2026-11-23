import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import { useEnVivo, useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

/**
 * Detalle de una caja. Se vuelve a pedir ante los eventos `caja` y `venta` (a lo más una vez cada 5 s)
 * y, sin conexión en vivo, cada 30 s. Un 4xx (por ejemplo un 404) no se reintenta.
 */
export function useCaja(id: number) {
  const clave = claves.cajas.una(id);
  const consulta = useQuery({
    queryKey: clave,
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/cajas/{id}', { params: { path: { id } } })),
    retry: (intentos, error) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1,
    refetchInterval: useIntervaloDeRespaldo(),
  });
  useEnVivo({ caja: [clave], venta: [clave] }, { cadaMs: 5000 });
  return consulta;
}
