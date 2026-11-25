import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type Equipo = components['schemas']['EquipoDeTerminal'];

export const CLAVE_EQUIPO = ['terminal', 'equipo'] as const;

const REINTENTOS = 3;
const ESPERA_BASE_MS = 1_000;

/**
 * Los datos del equipo a partir de su credencial (la cookie `grifo_terminal`): código, isla, estación,
 * mangueras y turno. Un 400 (sin credencial) o 403 (equipo desvinculado o desactivado) significa que hay
 * que activarlo; las pantallas lo usan para decidir a dónde ir. Un error de red o un 5xx se reintenta solo (3
 * veces, a 1, 2 y 4 s) antes de ofrecer «Reintentar»: la terminal puede abrir antes de que la red esté lista.
 */
export function useEquipo() {
  return useQuery({
    queryKey: CLAVE_EQUIPO,
    queryFn: async () => exigir(await clienteApi().POST('/api/v1/auth/terminal/equipo', { body: {} })),
    retry: (intentos, error) => intentos < REINTENTOS && !(error instanceof ErrorDeApi && error.estado < 500),
    retryDelay: (intento) => ESPERA_BASE_MS * 2 ** intento,
  });
}
