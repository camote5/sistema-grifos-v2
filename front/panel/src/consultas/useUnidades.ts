import { claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';
import { comoDecimalDeApi } from './envio';
import { sinReintentarLosCuatrocientos } from './useLinea';

export type Unidad = components['schemas']['UnidadResponse'];

/** Las unidades (placas) autorizadas de un cliente, activas y de baja. */
export function useUnidades(id: number) {
  return useQuery({
    queryKey: claves.clientes.unidades(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/clientes/{clienteId}/unidades', { params: { path: { clienteId: id } } })),
    retry: sinReintentarLosCuatrocientos,
  });
}

/** Lo que se envía de una unidad: topes como texto decimal; `productos` vacío = puede cargar cualquier combustible. */
export type DatosDeUnidad = {
  placa: string;
  descripcion?: string;
  topePorCarga?: string;
  topePorDia?: string;
  productos: number[];
  activa: boolean;
};

function cuerpoDe(v: DatosDeUnidad) {
  return {
    placa: v.placa,
    productos: v.productos,
    activa: v.activa,
    ...(v.descripcion !== undefined && { descripcion: v.descripcion }),
    ...(v.topePorCarga !== undefined && { topePorCarga: comoDecimalDeApi(v.topePorCarga) }),
    ...(v.topePorDia !== undefined && { topePorDia: comoDecimalDeApi(v.topePorDia) }),
  };
}

/** Crear o actualizar una unidad vuelve a pedir las unidades del cliente (con éxito o con error). */
export function useAccionesDeUnidades(id: number) {
  const cliente = useQueryClient();
  const alTerminar = () => void cliente.invalidateQueries({ queryKey: claves.clientes.unidades(id) });
  return {
    crear: useMutation({
      mutationFn: async (v: DatosDeUnidad) =>
        exigir(await clienteApi().POST('/api/v1/clientes/{clienteId}/unidades', { params: { path: { clienteId: id } }, body: cuerpoDe(v) })),
      onSettled: alTerminar,
    }),
    actualizar: useMutation({
      mutationFn: async ({ unidadId, ...v }: DatosDeUnidad & { unidadId: number }) =>
        exigir(
          await clienteApi().PUT('/api/v1/clientes/{clienteId}/unidades/{unidadId}', {
            params: { path: { clienteId: id, unidadId } },
            body: cuerpoDe(v),
          }),
        ),
      onSettled: alTerminar,
    }),
  };
}
