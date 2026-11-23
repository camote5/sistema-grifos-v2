import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useEnVivo, useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type EstacionDeLista = components['schemas']['EstacionResponse'];
export type DatosDeEmpresa = components['schemas']['EmpresaResponse'];
type EmpresaRequest = components['schemas']['EmpresaRequest'];

/** Un 4xx (404…) no se reintenta: la API ya dijo por qué. */
const sinReintentarLosCuatrocientos = (intentos: number, error: unknown) =>
  !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1;

/**
 * Todas las estaciones, también las inactivas. Un bloqueo hecho desde otra app llega con el aviso `bloqueo`
 * (a lo más una vez cada 5 s) y, sin conexión en vivo, la lista se vuelve a pedir cada 30 s.
 */
export function useEstaciones() {
  const clave = claves.estaciones.completa();
  const consulta = useQuery({
    queryKey: clave,
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/estaciones')),
    refetchInterval: useIntervaloDeRespaldo(),
  });
  useEnVivo({ bloqueo: [clave] }, { cadaMs: 5000 });
  return consulta;
}

export function useEstacion(id: number) {
  return useQuery({
    queryKey: claves.estaciones.una(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/estaciones/{id}', { params: { path: { id } } })),
    retry: sinReintentarLosCuatrocientos,
  });
}

/** Los datos de la empresa emisora; un 404 quiere decir que aún no se registraron (no es un fallo). */
export function useEmpresa(habilitada = true) {
  return useQuery({
    queryKey: claves.empresa.una(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/empresa')),
    retry: sinReintentarLosCuatrocientos,
    enabled: habilitada,
  });
}

/** Una estación nueva trae sus islas y terminales, y el Resumen la muestra: se vuelve a pedir todo eso. */
function useAccion<V, R>(accion: (valor: V) => Promise<R>, tambien: ReadonlyArray<readonly unknown[]> = []) {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: accion,
    onSettled: () => {
      void cliente.invalidateQueries({ queryKey: claves.estaciones.todo() });
      void cliente.invalidateQueries({ queryKey: claves.monitoreo.estaciones() });
      for (const queryKey of tambien) void cliente.invalidateQueries({ queryKey });
    },
  });
}

export function useAccionesDeEstaciones() {
  const api = clienteApi;
  return {
    crear: useAccion(
      async (v: components['schemas']['EstacionRequest']) => exigir(await api().POST('/api/v1/estaciones', { body: v })),
      [claves.islas.todo(), claves.terminales.todo()],
    ),
    actualizar: useAccion(async (v: { id: number } & components['schemas']['EstacionActualizacion']) => {
      const { id, ...cuerpo } = v;
      return exigir(await api().PUT('/api/v1/estaciones/{id}', { params: { path: { id } }, body: cuerpo }));
    }),
    /** Bloquear exige el motivo; desbloquear no lo lleva. */
    bloquear: useAccion(async (v: { id: number; bloquear: boolean; motivo?: string }) =>
      exigir(
        await api().POST('/api/v1/estaciones/{id}/bloqueo', {
          params: { path: { id: v.id } },
          body: { bloquear: v.bloquear, ...(v.motivo !== undefined && { motivo: v.motivo }) },
        }),
      ),
    ),
  };
}

export function useGuardarEmpresa() {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: async (datos: EmpresaRequest) => exigir(await clienteApi().PUT('/api/v1/empresa', { body: datos })),
    onSettled: () => void cliente.invalidateQueries({ queryKey: claves.empresa.una() }),
  });
}
