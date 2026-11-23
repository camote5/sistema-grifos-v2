import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useEnVivo, useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type DatosDeTerminal = components['schemas']['TerminalResponse'];
export type EquipoDeTerminal = components['schemas']['EquipoResponse'];
export type SesionDeTerminal = components['schemas']['SesionResponse'];

/** Un 4xx (404, 422…) no se reintenta: la API ya dijo por qué. */
const sinReintentarLosCuatrocientos = (intentos: number, error: unknown) =>
  !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1;

/**
 * Los avisos que cambian quién está en cada terminal: un ingreso que llega o se resuelve y un equipo que se
 * aprueba. Invalidan todo lo de terminales (lista, detalle, equipos y sesiones), a lo más una vez cada 5 s.
 */
function useAvisosDeTerminales() {
  const clave = claves.terminales.todo();
  useEnVivo(
    { pendientes: [clave], solicitud: [clave], resuelta: [clave], 'activacion-resuelta': [clave] },
    { cadaMs: 5000 },
  );
}

/** Las terminales de la estación (sin estación, todas); `habilitada` espera a que se conozca la estación. */
export function useTerminales(estacionId: number | undefined, habilitada = true) {
  const consulta = useQuery({
    queryKey: claves.terminales.lista(estacionId),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/terminales', { params: { query: { ...(estacionId !== undefined && { estacionId }) } } })),
    enabled: habilitada,
    refetchInterval: useIntervaloDeRespaldo(),
  });
  useAvisosDeTerminales();
  return consulta;
}

export function useTerminal(id: number) {
  const consulta = useQuery({
    queryKey: claves.terminales.una(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/terminales/{id}', { params: { path: { id } } })),
    retry: sinReintentarLosCuatrocientos,
    refetchInterval: useIntervaloDeRespaldo(),
  });
  useAvisosDeTerminales();
  return consulta;
}

/** Los equipos que tuvo la terminal, el vinculado primero según la API. */
export function useEquiposDeTerminal(id: number) {
  return useQuery({
    queryKey: claves.terminales.equipos(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/terminales/{id}/equipos', { params: { path: { id } } })),
    retry: sinReintentarLosCuatrocientos,
  });
}

/** Inicios de sesión entre dos días; sin fechas la API da los últimos 7 y con más de 31 días responde 422. */
export function useSesionesDeTerminal(id: number, desde?: string, hasta?: string) {
  return useQuery({
    queryKey: claves.terminales.sesiones(id, desde, hasta),
    queryFn: async () =>
      exigir(
        await clienteApi().GET('/api/v1/terminales/{id}/sesiones', {
          params: { path: { id }, query: { ...(desde !== undefined && { desde }), ...(hasta !== undefined && { hasta }) } },
        }),
      ),
    retry: sinReintentarLosCuatrocientos,
  });
}

/**
 * Una acción de escritura sobre una terminal. Con éxito o con error se vuelve a pedir todo lo de terminales
 * (otro administrador pudo hacer lo mismo y un 409 se muestra tal cual) las solicitudes (sacar a un operador
 * cuyo ingreso espera aprobación cambia el contador del menú) y el monitoreo del Resumen.
 */
function useAccion<V, R>(accion: (valor: V) => Promise<R>) {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: accion,
    onSettled: () => {
      void cliente.invalidateQueries({ queryKey: claves.terminales.todo() });
      void cliente.invalidateQueries({ queryKey: claves.solicitudes.todo() });
      // El Resumen muestra el ocupante de cada terminal, los operadores de cada isla y la terminal de cada caja.
      void cliente.invalidateQueries({ queryKey: claves.monitoreo.estaciones() });
    },
  });
}

export function useAccionesDeTerminal() {
  return {
    /** Activa o desactiva: el PUT lleva también el nombre y la isla que ya tiene la terminal. */
    cambiarEstado: useAccion(async (v: { terminal: DatosDeTerminal; activo: boolean }) =>
      exigir(
        await clienteApi().PUT('/api/v1/terminales/{id}', {
          params: { path: { id: v.terminal.id ?? 0 } },
          body: {
            nombre: v.terminal.nombre ?? '',
            activo: v.activo,
            ...(v.terminal.islaId != null && { islaId: v.terminal.islaId }),
          },
        }),
      ),
    ),
    desvincular: useAccion(async (id: number) =>
      exigir(await clienteApi().POST('/api/v1/terminales/{id}/desvincular', { params: { path: { id } } })),
    ),
    cerrarSesion: useAccion(async (sesionId: number) =>
      exigir(await clienteApi().POST('/api/v1/terminales/sesiones/{id}/cerrar', { params: { path: { id: sesionId } } })),
    ),
  };
}
