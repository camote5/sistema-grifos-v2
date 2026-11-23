import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

type Esquemas = components['schemas'];
export type Trabajador = Esquemas['TrabajadorResponse'];
export type Cuenta = Esquemas['UsuarioDetalle'];
export type ResumenDeTrabajador = Esquemas['ResumenDeTrabajador'];

/** Un 4xx (período rechazado, 404) no se reintenta: se muestra el mensaje de la API. */
const sinReintentar4xx = (intentos: number, error: unknown) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1;

/** Los trabajadores (ADMIN y DUENO); `q` busca por DNI o nombre. */
export function useTrabajadores(q: string) {
  return useQuery({
    queryKey: claves.personal.trabajadores(q),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/trabajadores', { params: { query: { ...(q !== '' && { q }) } } })),
    retry: sinReintentar4xx,
  });
}

/** Las cuentas de acceso: solo ADMIN, por eso `habilitada` (el DUENO no las pide). */
export function useCuentas(habilitada: boolean) {
  return useQuery({
    queryKey: claves.personal.usuarios(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/usuarios', { params: { query: {} } })),
    enabled: habilitada,
    retry: sinReintentar4xx,
  });
}

/** Horas y calificación por trabajador en un período; la API rechaza un período al revés o de más de 93 días. */
export function useResumenDePersonal(desde: string, hasta: string, habilitada: boolean) {
  return useQuery({
    queryKey: claves.personal.resumen(desde, hasta),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/personal/resumen', { params: { query: { desde, hasta } } })),
    enabled: habilitada,
    retry: sinReintentar4xx,
  });
}
