import { claves, exigir } from '@grifo/compartido/api';
import type { components, FiltrosHistorial } from '@grifo/compartido/api';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type CambioDeConfiguracion = components['schemas']['Cambio'];

/** Lo que la API entrega sin `limite`, y lo máximo que acepta. */
export const LIMITE_POR_DEFECTO = 100;
export const LIMITE_MAXIMO = 500;

/**
 * Los cambios de la configuración, lo más reciente primero. La API no tiene cursor: pagina solo con `limite`
 * (1 a 500). Pedir más es pedir un `limite` mayor: la respuesta siempre empieza en lo más reciente, así que lo
 * que ya se veía no se repite ni cambia de orden. Se conserva la lista anterior mientras llega la nueva.
 */
export function useHistorial(filtros: FiltrosHistorial) {
  return useQuery({
    queryKey: claves.historial.lista(filtros),
    queryFn: async () =>
      exigir(
        await clienteApi().GET('/api/v1/historial-configuracion', {
          params: {
            query: {
              ...(filtros.entidad !== undefined && { entidad: filtros.entidad }),
              ...(filtros.limite !== undefined && { limite: filtros.limite }),
            },
          },
        }),
      ),
    placeholderData: keepPreviousData,
    // Un 400 (límite inválido) no se reintenta: la API ya dijo por qué.
    retry: false,
  });
}
