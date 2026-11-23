import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useEnVivo } from '@grifo/compartido/en-vivo';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';
import { comoDecimalDeApi } from './envio';

export type Tanque = components['schemas']['TanqueResponse'];
export type RamalDeTanque = components['schemas']['RamalResponse'];
type Actualizacion = components['schemas']['TanqueActualizacion'];

/** Los tanques de la estación; `habilitada` espera a que se conozca la estación. */
export function useTanques(estacionId: number | undefined, habilitada: boolean) {
  return useQuery({
    queryKey: claves.tanques.lista(estacionId),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/tanques', { params: { query: { ...(estacionId !== undefined && { estacionId }) } } })),
    enabled: habilitada,
  });
}

/** Un tanque con sus ramales. Un 4xx (por ejemplo un 404) no se reintenta. */
export function useTanque(id: number) {
  return useQuery({
    queryKey: claves.tanques.uno(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/tanques/{id}', { params: { path: { id } } })),
    retry: (intentos, error) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1,
  });
}

/** Combustibles activos que puede guardar un tanque. Se vuelven a pedir ante un cambio de precio (`precio`). */
export function useCombustibles() {
  const consulta = useQuery({
    queryKey: claves.productos.lista({ tipo: 'COMBUSTIBLE', soloActivos: true }),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/productos', { params: { query: { tipo: 'COMBUSTIBLE', soloActivos: true } } })),
  });
  useEnVivo({ precio: [claves.productos.todo()] }, { cadaMs: 5000 });
  return consulta;
}

type Niveles = { codigo?: string; productoId?: number; capacidad?: string; minimo: string; critico: string; activo: boolean; ramales?: number };

/**
 * Una acción de escritura. Con éxito o con error se vuelven a pedir los tanques (otro administrador pudo
 * cambiar lo mismo a la vez; un 409 se muestra tal cual) y el monitoreo (el Resumen muestra los niveles).
 */
function useAccion<V, R>(accion: (valor: V) => Promise<R>) {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: accion,
    onSettled: () => {
      void cliente.invalidateQueries({ queryKey: claves.tanques.todo() });
      void cliente.invalidateQueries({ queryKey: claves.ramales.todo() });
      void cliente.invalidateQueries({ queryKey: claves.monitoreo.estaciones() });
    },
  });
}

export function useAccionesDeTanques() {
  return {
    crear: useAccion(async (v: Niveles & { estacionId: number; codigo: string; productoId: number; capacidad: string; ramales: number }) =>
      exigir(
        await clienteApi().POST('/api/v1/tanques', {
          body: {
            estacionId: v.estacionId,
            codigo: v.codigo,
            productoId: v.productoId,
            capacidadGal: comoDecimalDeApi(v.capacidad),
            nivelMinimoGal: comoDecimalDeApi(v.minimo),
            nivelCriticoGal: comoDecimalDeApi(v.critico),
            ramales: v.ramales,
          },
        }),
      ),
    ),
    actualizar: useAccion(async ({ id, ...v }: Niveles & { id: number }) => {
      const cuerpo: Actualizacion = {
        nivelMinimoGal: comoDecimalDeApi(v.minimo),
        nivelCriticoGal: comoDecimalDeApi(v.critico),
        activo: v.activo,
        ...(v.codigo !== undefined && { codigo: v.codigo }),
        ...(v.productoId !== undefined && { productoId: v.productoId }),
        ...(v.capacidad !== undefined && { capacidadGal: comoDecimalDeApi(v.capacidad) }),
        ...(v.ramales !== undefined && { ramales: v.ramales }),
      };
      return exigir(await clienteApi().PUT('/api/v1/tanques/{id}', { params: { path: { id } }, body: cuerpo }));
    }),
    eliminar: useAccion(async (id: number) =>
      exigir(await clienteApi().DELETE('/api/v1/tanques/{id}', { params: { path: { id } } })),
    ),
    retirarRamal: useAccion(async (v: { tanqueId: number; ramalId: number }) =>
      exigir(
        await clienteApi().DELETE('/api/v1/tanques/{id}/ramales/{ramalId}', {
          params: { path: { id: v.tanqueId, ramalId: v.ramalId } },
        }),
      ),
    ),
  };
}

export type AccionesDeTanques = ReturnType<typeof useAccionesDeTanques>;
