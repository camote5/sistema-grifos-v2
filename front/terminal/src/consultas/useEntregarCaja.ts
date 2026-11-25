import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';
import { comoDecimal } from './decimal';
import { CLAVE_PANEL } from './usePanelDeTerminal';
import type { PanelDeTerminal } from './usePanelDeTerminal';

export type EntregaDeCaja = { efectivoDeclarado: string; observacion: string };

/**
 * Entrega la caja del operador (`POST /cajas/actual/entrega`): el efectivo va como texto decimal y la observación solo
 * si la hay. Con éxito la caja deja de existir para vender: se quita del panel al instante (así el resumen no
 * muestra datos de la caja anterior) y se vuelve a pedir. Un 4xx (por ejemplo, ya no tenía caja abierta) también
 * vuelve a pedir el panel: la pantalla muestra lo que la API tiene.
 */
export function useEntregarCaja() {
  const consultas = useQueryClient();
  return useMutation({
    mutationFn: async ({ efectivoDeclarado, observacion }: EntregaDeCaja) =>
      exigir(
        await clienteApi().POST('/api/v1/cajas/actual/entrega', {
          body: { efectivoDeclarado: comoDecimal(efectivoDeclarado), ...(observacion.trim() !== '' && { observacion: observacion.trim() }) },
        }),
      ),
    onSuccess: () => {
      consultas.setQueryData<PanelDeTerminal>(CLAVE_PANEL, (panel) => {
        if (panel === undefined) return panel;
        const sinCaja = { ...panel };
        delete sinCaja.caja;
        return sinCaja;
      });
      consultas.removeQueries({ queryKey: ['terminal', 'ventas'] });
      void consultas.invalidateQueries({ queryKey: CLAVE_PANEL });
    },
    onError: (error) => {
      if (error instanceof ErrorDeApi && error.estado < 500) void consultas.invalidateQueries({ queryKey: CLAVE_PANEL });
    },
  });
}
