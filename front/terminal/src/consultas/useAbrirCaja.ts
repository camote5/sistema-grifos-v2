import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';
import { comoDecimal } from './decimal';
import { CLAVE_PANEL } from './usePanelDeTerminal';

/**
 * Abre la caja del operador con su monto inicial (texto decimal). Con éxito, o con un 409 (ya tenía una caja
 * abierta), se vuelve a pedir el panel: la pantalla pasa sola a la venta.
 */
export function useAbrirCaja() {
  const consultas = useQueryClient();
  return useMutation({
    mutationFn: async (montoInicial: string) =>
      exigir(await clienteApi().POST('/api/v1/cajas', { body: { montoInicial: comoDecimal(montoInicial) } })),
    onSuccess: () => consultas.invalidateQueries({ queryKey: CLAVE_PANEL }),
    onError: (error) => {
      if (error instanceof ErrorDeApi && error.estado === 409) void consultas.invalidateQueries({ queryKey: CLAVE_PANEL });
    },
  });
}
