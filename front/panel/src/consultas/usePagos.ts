import { claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { archivosApi, clienteApi } from './cliente';
import { comoDecimalDeApi } from './envio';
import { guardar } from './guardar';

export type PagoDeCredito = components['schemas']['PagoCreditoResponse'];
export type DevolucionDeCredito = components['schemas']['DevolucionResponse'];
export type Adjunto = components['schemas']['AdjuntoResponse'];

/**
 * Todo pago, anulación, adjunto o devolución mueve la deuda, el disponible, los períodos, el estado de cuenta
 * y la fila del cliente en la lista: se vuelve a pedir todo lo de clientes, con éxito o con error (el rechazo
 * suele ser porque otra persona ya cambió el registro).
 */
function useEscritura<V, R>(accion: (valor: V) => Promise<R>) {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: accion,
    onSettled: () => void cliente.invalidateQueries({ queryKey: claves.clientes.todo() }),
  });
}

export type DatosDePago = { monto: string; medio: string; referencia?: string; observacion?: string; uuid: string };

export function useAccionesDePagos(id: number) {
  const path = { clienteId: id };
  return {
    /** El pago va como JSON con el monto como texto; el mismo `uuid` otra vez devuelve el pago ya registrado. */
    registrar: useEscritura(async (v: DatosDePago) =>
      exigir(
        await clienteApi().POST('/api/v1/clientes/{clienteId}/pagos', {
          params: { path },
          body: {
            monto: comoDecimalDeApi(v.monto),
            medio: v.medio,
            uuid: v.uuid,
            ...(v.referencia !== undefined && { referencia: v.referencia }),
            ...(v.observacion !== undefined && { observacion: v.observacion }),
          },
        }),
      ),
    ),
    anular: useEscritura(async (v: { pagoId: number; motivo: string }) =>
      exigir(
        await clienteApi().POST('/api/v1/clientes/{clienteId}/pagos/{pagoId}/anular', {
          params: { path: { ...path, pagoId: v.pagoId } },
          body: { motivo: v.motivo },
        }),
      ),
    ),
    /** Un archivo a un pago o a una devolución (multipart, parte `archivo`). */
    adjuntar: useEscritura((v: { de: 'pagos' | 'devoluciones'; registroId: number; archivo: File }) =>
      archivosApi().subir<Adjunto>(`/api/v1/clientes/${id}/${v.de}/${v.registroId}/documentos`, v.archivo),
    ),
    registrarDevolucion: useEscritura(async (v: { devolucionId: number; medio: string; referencia?: string }) =>
      exigir(
        await clienteApi().POST('/api/v1/clientes/{clienteId}/devoluciones/{devolucionId}/registrar', {
          params: { path: { ...path, devolucionId: v.devolucionId } },
          body: { medio: v.medio, ...(v.referencia !== undefined && { referencia: v.referencia }) },
        }),
      ),
    ),
  };
}

/** Baja un archivo con la sesión (un `<a href>` no lleva el token) y lo entrega al navegador con el nombre de la API. */
export async function descargarArchivo(ruta: string, respaldo: string): Promise<string> {
  const { blob, nombre } = await archivosApi().descargar(ruta, respaldo);
  guardar(blob, nombre);
  return nombre;
}
