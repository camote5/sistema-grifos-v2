import { claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type Isla = components['schemas']['IslaResponse'];
export type Surtidor = components['schemas']['SurtidorResponse'];
export type Manguera = components['schemas']['MangueraResponse'];
export type Ramal = components['schemas']['RamalResponse'];

/** Las islas de la estación con sus surtidores y mangueras; `habilitada` espera a que se conozca la estación. */
export function useIslas(estacionId: number | undefined, habilitada: boolean) {
  return useQuery({
    queryKey: claves.islas.lista(estacionId),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/islas', { params: { query: { ...(estacionId !== undefined && { estacionId }) } } })),
    enabled: habilitada,
  });
}

/** Ramales sin manguera: solo el ADMIN los necesita (agregar y reasignar mangueras). */
export function useRamalesLibres(estacionId: number | undefined, habilitada: boolean) {
  return useQuery({
    queryKey: claves.ramales.libres(estacionId),
    queryFn: async () =>
      exigir(
        await clienteApi().GET('/api/v1/ramales', {
          params: { query: { soloLibres: true, ...(estacionId !== undefined && { estacionId }) } },
        }),
      ),
    enabled: habilitada,
  });
}

/**
 * Una acción de escritura. Con éxito o con error se vuelven a pedir las islas y los ramales libres (otro
 * administrador pudo cambiar lo mismo a la vez; un 409 se muestra tal cual y la lista queda al día) y el
 * monitoreo (el Resumen muestra las islas).
 */
function useAccion<V, R>(accion: (valor: V) => Promise<R>) {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: accion,
    onSettled: () => {
      void cliente.invalidateQueries({ queryKey: claves.islas.todo() });
      void cliente.invalidateQueries({ queryKey: claves.ramales.todo() });
      void cliente.invalidateQueries({ queryKey: claves.monitoreo.estaciones() });
    },
  });
}

type DeSurtidor = { islaId: number; surtidorId: number };
type DeManguera = DeSurtidor & { mangueraId: number };

export function useAccionesDeIslas() {
  const api = clienteApi;
  return {
    agregarIsla: useAccion(async (estacionId: number) =>
      exigir(await api().POST('/api/v1/islas', { body: { estacionId } })),
    ),
    actualizarIsla: useAccion(async (v: { id: number; nombre: string; activo: boolean; codigo?: string }) =>
      exigir(
        await api().PUT('/api/v1/islas/{id}', {
          params: { path: { id: v.id } },
          body: { nombre: v.nombre, activo: v.activo, ...(v.codigo !== undefined && { codigo: v.codigo }) },
        }),
      ),
    ),
    eliminarIsla: useAccion(async (id: number) =>
      exigir(await api().DELETE('/api/v1/islas/{id}', { params: { path: { id } } })),
    ),
    agregarSurtidor: useAccion(async (islaId: number) =>
      exigir(await api().POST('/api/v1/islas/{id}/surtidores', { params: { path: { id: islaId } } })),
    ),
    actualizarSurtidor: useAccion(async (v: DeSurtidor & { activo: boolean }) =>
      exigir(
        await api().PUT('/api/v1/islas/{id}/surtidores/{surtidorId}', {
          params: { path: { id: v.islaId, surtidorId: v.surtidorId } },
          body: { activo: v.activo },
        }),
      ),
    ),
    eliminarSurtidor: useAccion(async (v: DeSurtidor) =>
      exigir(
        await api().DELETE('/api/v1/islas/{id}/surtidores/{surtidorId}', {
          params: { path: { id: v.islaId, surtidorId: v.surtidorId } },
        }),
      ),
    ),
    agregarManguera: useAccion(async (v: DeSurtidor & { ramalId: number }) =>
      exigir(
        await api().POST('/api/v1/islas/{id}/surtidores/{surtidorId}/mangueras', {
          params: { path: { id: v.islaId, surtidorId: v.surtidorId } },
          body: { ramalId: v.ramalId },
        }),
      ),
    ),
    actualizarManguera: useAccion(async (v: DeManguera & { ramalId: number; activo: boolean }) =>
      exigir(
        await api().PUT('/api/v1/islas/{id}/surtidores/{surtidorId}/mangueras/{mangueraId}', {
          params: { path: { id: v.islaId, surtidorId: v.surtidorId, mangueraId: v.mangueraId } },
          body: { ramalId: v.ramalId, activo: v.activo },
        }),
      ),
    ),
    eliminarManguera: useAccion(async (v: DeManguera) =>
      exigir(
        await api().DELETE('/api/v1/islas/{id}/surtidores/{surtidorId}/mangueras/{mangueraId}', {
          params: { path: { id: v.islaId, surtidorId: v.surtidorId, mangueraId: v.mangueraId } },
        }),
      ),
    ),
  };
}

export type AccionesDeIslas = ReturnType<typeof useAccionesDeIslas>;
