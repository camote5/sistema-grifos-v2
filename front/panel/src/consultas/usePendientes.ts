import type { PendientesDelAsistente } from '@grifo/compartido/api';
import { useEnVivo } from '@grifo/compartido/en-vivo';
import { useQuery } from '@tanstack/react-query';
import { asistenteApi } from './cliente';

export const CLAVE_PENDIENTES = ['asistente', 'pendientes'] as const;
const CADA_MINUTO = 60_000;
const CADA_CINCO_SEGUNDOS = 5000;

/**
 * Lo que sigue sin resolver, por prioridad (backend 4.28, «Pendientes»): la lista fija sobre el chat de PetroIA. El
 * asistente la calcula del estado real cada vez y no guarda nada, así que solo hay que volver a pedirla: al abrir el
 * chat (siempre, aunque se haya pedido hace poco), cada 60 s y cuando llega un aviso en vivo que puede cambiarla (a lo
 * más una vez cada 5 s: los avisos llegan en ráfaga, `comprobante` sale con cada actualización de un comprobante). Al
 * cerrar el chat no se conserva: al volver a abrir no se muestra una lista vieja mientras llega la nueva.
 *
 * Si la consulta falla (red, 403, 503) devuelve `undefined` aunque antes hubiera respondido: no se muestra una lista
 * que ya no se puede confirmar, y el chat sigue igual. No se reintenta: la siguiente vuelta lo vuelve a pedir.
 */
export function usePendientes(): PendientesDelAsistente | undefined {
  const consulta = useQuery({
    queryKey: CLAVE_PENDIENTES,
    queryFn: ({ signal }) => asistenteApi().pendientes(signal),
    refetchInterval: CADA_MINUTO,
    refetchOnMount: 'always',
    staleTime: 0,
    gcTime: 0,
    retry: false,
  });
  const clave = [CLAVE_PENDIENTES];
  useEnVivo(
    {
      novedad: clave,
      pendientes: clave,
      solicitud: clave,
      resuelta: clave,
      activacion: clave,
      'activacion-resuelta': clave,
      bloqueo: clave,
      caja: clave,
      comprobante: clave,
    },
    { cadaMs: CADA_CINCO_SEGUNDOS },
  );
  return consulta.isError ? undefined : consulta.data;
}
