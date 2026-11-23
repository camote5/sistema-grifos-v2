import { claves, exigir, leerSiguiente } from '@grifo/compartido/api';
import type { components, FiltrosComprobantes } from '@grifo/compartido/api';
import { useEnVivo, useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type Comprobante = components['schemas']['ComprobanteResponse'];
export type EnviosSunat = components['schemas']['EnviosSunatResponse'];

/** Una parte de la lista y el cursor (`X-Siguiente`) de la siguiente, o null si no hay más. */
export type ParteDeComprobantes = { filas: Comprobante[]; siguiente: string | null };

export const TAMANO_DE_PARTE = 50;

/**
 * Lista de comprobantes por partes de 50 (los más nuevos primero). Cada parte lleva `fecha` y `limite`
 * y, desde la segunda, `antesDe` con el cursor de la anterior. Con `numero` la API busca directo y no
 * pagina: no se manda `limite`.
 *
 * La lista no se mueve sola (regla P): sin refresco al volver a la ventana ni por intervalo; las filas
 * nuevas se piden cuando el usuario lo decide (reiniciar la consulta) y las acciones reemplazan su fila.
 */
export function useComprobantes(filtros: FiltrosComprobantes) {
  return useInfiniteQuery({
    queryKey: claves.comprobantes.lista(filtros),
    initialPageParam: null as string | null,
    queryFn: async ({ pageParam }): Promise<ParteDeComprobantes> => {
      const buscaPorNumero = filtros.numero !== undefined;
      const { data, response } = await clienteApi()
        .GET('/api/v1/comprobantes', {
          params: {
            query: {
              ...(filtros.fecha !== undefined && { fecha: filtros.fecha }),
              ...(filtros.estado !== undefined && { estado: filtros.estado }),
              ...(filtros.tipo !== undefined && { tipo: filtros.tipo }),
              ...(filtros.estacionId !== undefined && { estacionId: filtros.estacionId }),
              ...(buscaPorNumero && { numero: filtros.numero }),
              ...(!buscaPorNumero && { limite: TAMANO_DE_PARTE }),
              ...(pageParam !== null && { antesDe: pageParam }),
            },
          },
        })
        .then((resultado) => ({ data: exigir(resultado), response: resultado.response }));
      return { filas: data, siguiente: leerSiguiente(response) };
    },
    getNextPageParam: (ultima) => ultima.siguiente ?? undefined,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
}

/**
 * Todos los comprobantes de un día (`GET /comprobantes?fecha=` sin `limite` devuelve el día completo).
 * Alimenta los conteos por estado, el título, el pie y el CSV. Es otra consulta que la lista paginada:
 * se invalida con los avisos en vivo (a lo más una vez cada 5 s) y nunca reinicia la tabla.
 */
export function useComprobantesDelDia(fecha: string, estacionId?: number, habilitada = true) {
  const clave = claves.comprobantes.delDia(fecha, estacionId);
  const consulta = useQuery({
    queryKey: clave,
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/comprobantes', { params: { query: { fecha, ...(estacionId !== undefined && { estacionId }) } } })),
    enabled: habilitada,
    refetchInterval: useIntervaloDeRespaldo(),
  });
  useEnVivo({ venta: [clave], comprobante: [clave] }, { cadaMs: 5000 });
  return consulta;
}

/**
 * Conteos de la cola de envíos a SUNAT. Sí se invalida con cada evento de venta o comprobante (a lo
 * más una vez cada 5 s) y, sin conexión en vivo, se pide cada 30 s.
 */
export function useEnviosSunat(estacionId?: number, habilitada = true) {
  const clave = claves.comprobantes.envios(estacionId);
  const consulta = useQuery({
    queryKey: clave,
    queryFn: async () =>
      exigir(
        await clienteApi().GET('/api/v1/comprobantes/envios', {
          params: { query: estacionId === undefined ? {} : { estacionId } },
        }),
      ),
    enabled: habilitada,
    refetchInterval: useIntervaloDeRespaldo(),
  });
  useEnVivo({ venta: [clave], comprobante: [clave] }, { cadaMs: 5000 });
  return consulta;
}
