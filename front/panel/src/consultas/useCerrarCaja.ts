import { claves, exigir } from '@grifo/compartido/api';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';

type SolicitudDeCierre = { id: number; efectivoContado: string; observacion?: string };

/**
 * «Cerrar caja» (ADMIN). Al terminar, con éxito o con error, se piden de nuevo las cajas y el detalle
 * (otro administrador pudo cerrarla o cambió de estado) y el monitoreo (las cajas por cerrar).
 */
export function useCerrarCaja() {
  const cliente = useQueryClient();
  const actualizar = () => {
    void cliente.invalidateQueries({ queryKey: claves.cajas.todo() });
    void cliente.invalidateQueries({ queryKey: claves.monitoreo.estaciones() });
  };
  return useMutation({
    mutationFn: async ({ id, efectivoContado, observacion }: SolicitudDeCierre) => {
      return exigir(
        await clienteApi().POST('/api/v1/cajas/{id}/cierre', {
          params: { path: { id } },
          // El documento tipa BigDecimal como number; el efectivo viaja como TEXTO decimal (frontend.md §1.10).
          body: { efectivoContado: efectivoContado as unknown as number, ...(observacion !== undefined && { observacion }) },
        }),
      );
    },
    onSettled: actualizar,
  });
}
