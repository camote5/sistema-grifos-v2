import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';
import { comoDecimalDeApi } from './envio';

export type Linea = components['schemas']['LineaResponse'];
export type HistorialDeLinea = components['schemas']['HistorialResponse'];
export type PeriodoDeCredito = components['schemas']['PeriodoCredito'];
export type CuentaDelMes = components['schemas']['EstadoDeCuenta'];
export type CargoACredito = components['schemas']['CargoCredito'];

/** Un 4xx (404, 400 por un mes inválido…) no se reintenta: la API ya dijo por qué. */
export const sinReintentarLosCuatrocientos = (intentos: number, error: unknown) =>
  !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1;

/** Estado, límite, deuda, disponible e historial de la línea de un cliente. */
export function useLinea(id: number) {
  return useQuery({
    queryKey: claves.clientes.linea(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/clientes/{clienteId}/linea', { params: { path: { clienteId: id } } })),
    retry: sinReintentarLosCuatrocientos,
  });
}

/** Los meses de la línea con lo cargado, pagado y pendiente de cada uno (el selector del estado de cuenta). */
export function usePeriodos(id: number) {
  return useQuery({
    queryKey: claves.clientes.periodos(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/clientes/{clienteId}/periodos', { params: { path: { clienteId: id } } })),
    retry: sinReintentarLosCuatrocientos,
  });
}

/** El estado de cuenta de un mes (`AAAA-MM`); sin mes, la API responde el actual. */
export function useCuenta(id: number, mes: string | undefined) {
  return useQuery({
    queryKey: claves.clientes.cuenta(id, mes),
    queryFn: async () =>
      exigir(
        await clienteApi().GET('/api/v1/clientes/{clienteId}/cuenta', {
          params: { path: { clienteId: id }, query: mes === undefined ? {} : { mes } },
        }),
      ),
    // Al cambiar de mes se sigue mostrando el anterior hasta que llegue el nuevo: el selector y el resto de la
    // página no se desmontan (el foco del teclado se conserva), igual que `useHistorial`.
    placeholderData: keepPreviousData,
    retry: sinReintentarLosCuatrocientos,
  });
}

/**
 * Cambiar la línea mueve el disponible, el estado de cuenta, los períodos y la fila del cliente en la lista:
 * se vuelve a pedir todo lo de clientes, con éxito o con error (otro administrador pudo cambiar lo mismo).
 */
export function useCambiarLinea(id: number) {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: async (v: { estado?: string; limite?: string; motivo: string }) =>
      exigir(
        await clienteApi().POST('/api/v1/clientes/{clienteId}/linea', {
          params: { path: { clienteId: id } },
          body: {
            motivo: v.motivo,
            ...(v.estado !== undefined && { estado: v.estado }),
            ...(v.limite !== undefined && { limite: comoDecimalDeApi(v.limite) }),
          },
        }),
      ),
    onSettled: () => void cliente.invalidateQueries({ queryKey: claves.clientes.todo() }),
  });
}
