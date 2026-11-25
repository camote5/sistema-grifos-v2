import { exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useIntervaloDeRespaldo } from '@grifo/compartido/en-vivo';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type PanelDeTerminal = components['schemas']['PanelTerminal'];
export type Combustible = components['schemas']['Combustible'];
export type MangueraDeCombustible = components['schemas']['MangueraDeCombustible'];

export const CLAVE_PANEL = ['terminal', 'panel'] as const;

/**
 * Todo lo que la venta necesita de la terminal: operador, turno, estación (bloqueada o no), la caja abierta
 * (`null` si no hay) y los combustibles de la isla con su precio vigente y sus mangueras.
 */
export function usePanelDeTerminal() {
  // Con el aviso en vivo caído (respaldo) el panel se vuelve a pedir cada 30 s.
  const refetchInterval = useIntervaloDeRespaldo();
  return useQuery({
    refetchInterval,
    queryKey: CLAVE_PANEL,
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/terminales/actual')),
  });
}
