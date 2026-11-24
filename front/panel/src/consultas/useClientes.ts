import { ErrorDeApi, claves, exigir, leerSiguiente } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';
import { comoDecimalDeApi } from './envio';

export type Cliente = components['schemas']['ClienteResponse'];

/** Una parte de la lista y el cursor (`X-Siguiente`) de la siguiente, o null si no hay más. */
export type ParteDeClientes = { filas: Cliente[]; siguiente: string | null };

export const TAMANO_DE_PARTE = 50;

/**
 * Clientes con crédito por partes de 50 (`q`, `limite` y `antesDe` con el cursor de la anterior). La deuda,
 * el disponible y el estado de la línea vienen en cada fila: no hay una consulta por cliente. La lista no se
 * mueve sola: se vuelve a pedir cuando cambia `q` (otra clave) o cuando una escritura la invalida.
 */
export function useClientes(q: string) {
  return useInfiniteQuery({
    queryKey: claves.clientes.lista(q),
    initialPageParam: null as string | null,
    queryFn: async ({ pageParam }): Promise<ParteDeClientes> => {
      const resultado = await clienteApi().GET('/api/v1/clientes', {
        params: { query: { limite: TAMANO_DE_PARTE, ...(q !== '' && { q }), ...(pageParam !== null && { antesDe: pageParam }) } },
      });
      return { filas: exigir(resultado), siguiente: leerSiguiente(resultado.response) };
    },
    getNextPageParam: (ultima) => ultima.siguiente ?? undefined,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
}

/** Un cliente. Un 4xx (por ejemplo un 404) no se reintenta. */
export function useCliente(id: number, habilitada = true) {
  return useQuery({
    queryKey: claves.clientes.uno(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/clientes/{id}', { params: { path: { id } } })),
    retry: (intentos, error) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1,
    enabled: habilitada,
  });
}

type Registro = { ruc: string; telefono?: string; email?: string; limite: string };
type Edicion = { id: number; razonSocial: string; direccion?: string; telefono?: string; email?: string; limite: string; activo: boolean };

/** Escribir un cliente invalida todo lo de clientes: la lista (deuda, disponible), su línea y su estado de cuenta. */
export function useAccionesDeCliente() {
  const cliente = useQueryClient();
  const alTerminar = () => void cliente.invalidateQueries({ queryKey: claves.clientes.todo() });
  return {
    crear: useMutation({
      mutationFn: async (v: Registro) =>
        exigir(
          await clienteApi().POST('/api/v1/clientes', {
            body: {
              ruc: v.ruc,
              limiteCredito: comoDecimalDeApi(v.limite),
              ...(v.telefono !== undefined && { telefono: v.telefono }),
              ...(v.email !== undefined && { email: v.email }),
            },
          }),
        ),
      onSettled: alTerminar,
    }),
    actualizar: useMutation({
      mutationFn: async ({ id, ...v }: Edicion) =>
        exigir(
          await clienteApi().PUT('/api/v1/clientes/{id}', {
            params: { path: { id } },
            body: {
              razonSocial: v.razonSocial,
              limiteCredito: comoDecimalDeApi(v.limite),
              activo: v.activo,
              ...(v.direccion !== undefined && { direccion: v.direccion }),
              ...(v.telefono !== undefined && { telefono: v.telefono }),
              ...(v.email !== undefined && { email: v.email }),
            },
          }),
        ),
      onSettled: alTerminar,
    }),
  };
}
