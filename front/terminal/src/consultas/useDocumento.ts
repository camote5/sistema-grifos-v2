import { exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type DocumentoConsultado = components['schemas']['DocumentoConsultado'];

/**
 * Lo que se sabe de un DNI (8 dígitos) o RUC (11): nombre oficial y, si es cliente con crédito, su línea,
 * disponible y unidades. Solo se consulta con el número completo.
 */
export function useDocumento(numero: string) {
  const completo = numero.length === 8 || numero.length === 11;
  return useQuery({
    queryKey: ['terminal', 'documento', numero],
    queryFn: async ({ signal }) =>
      exigir(await clienteApi().GET('/api/v1/clientes/documento/{numero}', { params: { path: { numero } }, signal })),
    enabled: completo,
    staleTime: 30_000,
  });
}
