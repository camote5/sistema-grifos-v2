import { exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type Equipo = components['schemas']['EquipoDeTerminal'];

export const CLAVE_EQUIPO = ['terminal', 'equipo'] as const;

/**
 * Los datos del equipo a partir de su credencial (la cookie `grifo_terminal`): código, isla, estación,
 * mangueras y turno. Un 400 (sin credencial) o 403 (equipo desvinculado o desactivado) significa que hay
 * que activarlo; las pantallas lo usan para decidir a dónde ir.
 */
export function useEquipo() {
  return useQuery({
    queryKey: CLAVE_EQUIPO,
    queryFn: async () => exigir(await clienteApi().POST('/api/v1/auth/terminal/equipo', { body: {} })),
    retry: false,
  });
}
