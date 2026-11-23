import { claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useEnVivo, useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type IngresoPendiente = components['schemas']['SolicitudResponse'];
export type EquipoPendiente = components['schemas']['ActivacionPendiente'];
export type CodigoDeActivacion = components['schemas']['CodigoDeActivacion'];

/**
 * Los ingresos de operadores por aprobar y los equipos que piden activarse, de todas las estaciones (el
 * contador del menú cuenta lo mismo que la lista). Esta lectura no se mantiene sola: el menú, que el Marco
 * monta siempre para el administrador, la mantiene al día con `useTotalDeSolicitudes`.
 */
export function useSolicitudes() {
  const ingresos = useQuery({
    queryKey: claves.solicitudes.ingresos(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/terminales/solicitudes')),
  });
  const equipos = useQuery({
    queryKey: claves.solicitudes.equipos(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/terminales/activaciones')),
  });
  return { ingresos, equipos };
}

/**
 * Total del contador del menú: siempre la suma de lo que dice el servidor (nunca +1/−1 local, así no queda
 * negativo ni fijo). Se vuelve a pedir con cada aviso del administrador (a lo más cada 5 s), al ponerse al
 * día tras una caída y, sin conexión en vivo, cada 30 s. `undefined` hasta que llegan las dos listas.
 */
export function useTotalDeSolicitudes(): number | undefined {
  const intervalo = useIntervaloDeRespaldo();
  const ingresos = useQuery({
    queryKey: claves.solicitudes.ingresos(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/terminales/solicitudes')),
    refetchInterval: intervalo,
  });
  const equipos = useQuery({
    queryKey: claves.solicitudes.equipos(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/terminales/activaciones')),
    refetchInterval: intervalo,
  });
  const clave = claves.solicitudes.todo();
  useEnVivo(
    { pendientes: [clave], solicitud: [clave], resuelta: [clave], activacion: [clave], 'activacion-resuelta': [clave] },
    { cadaMs: 5000 },
  );
  return ingresos.data === undefined || equipos.data === undefined ? undefined : ingresos.data.length + equipos.data.length;
}

/**
 * Una acción de escritura. Con éxito o con error se vuelven a pedir las solicitudes (otro administrador pudo
 * atender la misma: el 409 se muestra y no queda fila fantasma), las terminales (el ocupante o el equipo
 * cambian) y el monitoreo (el Resumen muestra los ingresos por aprobar).
 */
function useAccion<V, R>(accion: (valor: V) => Promise<R>, opciones: { gcTime?: number } = {}) {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: accion,
    ...opciones,
    onSettled: () => {
      void cliente.invalidateQueries({ queryKey: claves.solicitudes.todo() });
      void cliente.invalidateQueries({ queryKey: claves.terminales.todo() });
      void cliente.invalidateQueries({ queryKey: claves.monitoreo.estaciones() });
    },
  });
}

export function useAccionesDeSolicitudes() {
  return {
    aprobarIngreso: useAccion(async (sesionId: number) =>
      exigir(await clienteApi().POST('/api/v1/terminales/sesiones/{id}/aprobar', { params: { path: { id: sesionId } } })),
    ),
    rechazarIngreso: useAccion(async (v: { sesionId: number; motivo: string }) =>
      exigir(
        await clienteApi().POST('/api/v1/terminales/sesiones/{id}/rechazar', {
          params: { path: { id: v.sesionId } },
          body: { motivo: v.motivo },
        }),
      ),
    ),
    // La respuesta trae el código de activación, que se muestra una sola vez: no se guarda en la caché de mutaciones.
    aprobarEquipo: useAccion(
      async (v: { id: number; terminalId: number }) =>
        exigir(
          await clienteApi().POST('/api/v1/terminales/activaciones/{id}/aprobar', {
            params: { path: { id: v.id } },
            body: { terminalId: v.terminalId },
          }),
        ),
      { gcTime: 0 },
    ),
    rechazarEquipo: useAccion(async (v: { id: number; motivo: string }) =>
      exigir(
        await clienteApi().POST('/api/v1/terminales/activaciones/{id}/rechazar', {
          params: { path: { id: v.id } },
          body: { motivo: v.motivo },
        }),
      ),
    ),
  };
}
