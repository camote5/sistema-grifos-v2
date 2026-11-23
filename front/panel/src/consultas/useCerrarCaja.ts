import { claves, exigir } from '@grifo/compartido/api';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';

type SolicitudDeCierre = { id: number; efectivoContado: string; observacion?: string };

/**
 * El cuerpo real de `POST /cajas/{id}/cierre`. El documento OpenAPI lo tipa con otro `CierreRequest`
 * (el de las lecturas del contómetro, con el mismo nombre simple), así que el tipo generado no sirve:
 * se declara el cuerpo de la API aquí. El efectivo viaja como TEXTO decimal, nunca como número.
 */
type CuerpoDeCierre = { efectivoContado: string; observacion?: string };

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
      const cuerpo: CuerpoDeCierre = { efectivoContado, ...(observacion !== undefined && { observacion }) };
      return exigir(
        await clienteApi().POST('/api/v1/cajas/{id}/cierre', {
          params: { path: { id } },
          body: cuerpo as unknown as { lecturaFinal: number },
        }),
      );
    },
    onSettled: actualizar,
  });
}
