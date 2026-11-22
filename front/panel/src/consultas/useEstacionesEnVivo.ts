import { claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useEnVivo, useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type EstacionEnVivo = components['schemas']['EstacionEnVivo'];

/**
 * Monitoreo de todas las estaciones. Se vuelve a pedir ante los eventos que lo cambian (a lo más una
 * vez cada 5 s, regla de la API) y, mientras no hay conexión en vivo, cada 30 s como respaldo.
 */
export function useEstacionesEnVivo() {
  const consulta = useQuery({
    queryKey: claves.monitoreo.estaciones(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/monitoreo/estaciones')),
    refetchInterval: useIntervaloDeRespaldo(),
  });
  const clave = claves.monitoreo.estaciones();
  useEnVivo(
    { venta: [clave], caja: [clave], precio: [clave], bloqueo: [clave], comprobante: [clave] },
    { cadaMs: 5000 },
  );
  return consulta;
}
