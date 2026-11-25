import { exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type Operador = components['schemas']['OperadorDeTerminal'];

/** Los operadores activos con PIN, para la pantalla de ingreso; la API los pide con la credencial del equipo (su cookie). */
export function useOperadores(habilitada: boolean) {
  return useQuery({
    queryKey: ['terminal', 'operadores'],
    queryFn: async () => exigir(await clienteApi().POST('/api/v1/auth/terminal/operadores', { body: {} })),
    enabled: habilitada,
    retry: false,
  });
}
