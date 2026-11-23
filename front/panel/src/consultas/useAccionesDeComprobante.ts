import { claves, exigir } from '@grifo/compartido/api';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import type { InfiniteData, QueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';
import type { Comprobante, ParteDeComprobantes } from './useComprobantes';

/**
 * Reemplaza en todas las listas cargadas la fila de ese comprobante, sin tocar las demás filas ni las
 * partes ya cargadas: la tabla no se reinicia ni salta.
 */
function reemplazarFila(cliente: QueryClient, nueva: Comprobante) {
  cliente.setQueriesData<InfiniteData<ParteDeComprobantes, string | null>>(
    { queryKey: claves.comprobantes.todo(), predicate: (consulta) => consulta.queryKey[1] === 'lista' },
    (datos) =>
      datos && {
        ...datos,
        pages: datos.pages.map((parte) => ({
          ...parte,
          filas: parte.filas.map((fila) => (fila.id === nueva.id ? nueva : fila)),
        })),
      },
  );
}

/** Tras una acción cambian los conteos de la cola y los del día: se vuelven a pedir (la lista no se toca). */
function actualizarEnvios(cliente: QueryClient) {
  void cliente.invalidateQueries({ queryKey: [...claves.comprobantes.todo(), 'envios'] });
  void cliente.invalidateQueries({ queryKey: [...claves.comprobantes.todo(), 'delDia'] });
}

/** «Reintentar» (ADMIN): pone el comprobante primero en la cola; la respuesta es el mismo comprobante. */
export function useReintentar() {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: async (id: number) =>
      exigir(await clienteApi().POST('/api/v1/comprobantes/{id}/reintentar', { params: { path: { id } } })),
    onSuccess: (comprobante) => {
      reemplazarFila(cliente, comprobante);
      actualizarEnvios(cliente);
    },
  });
}

type SolicitudDeAnulacion = { id: number; motivo: '01' | '02'; descripcion: string };

/**
 * «Anular» (ADMIN): emite la nota de crédito. La respuesta es la NOTA, no el original; el original
 * se pide aparte para reemplazar su fila (pasa a ANULADO cuando SUNAT acepta la nota). Si esa segunda
 * petición falla la anulación igual se logró: la fila queda como estaba y la API responde 409 si se repite.
 */
export function useAnular() {
  const cliente = useQueryClient();
  return useMutation({
    mutationFn: async ({ id, motivo, descripcion }: SolicitudDeAnulacion): Promise<Comprobante | null> => {
      exigir(
        await clienteApi().POST('/api/v1/comprobantes/{id}/nota-credito', {
          params: { path: { id } },
          body: { motivo, descripcion },
        }),
      );
      try {
        return exigir(await clienteApi().GET('/api/v1/comprobantes/{id}', { params: { path: { id } } }));
      } catch {
        return null;
      }
    },
    onSuccess: (original) => {
      if (original) reemplazarFila(cliente, original);
      actualizarEnvios(cliente);
    },
  });
}

type SolicitudDeDescarga = { id: number; numeroCompleto: string; formato: 'xml' | 'cdr' };

/** Nombre del archivo según la API (`Content-Disposition`); si falta, uno derivado del número. */
function nombreDeArchivo(respuesta: Response, { numeroCompleto, formato }: SolicitudDeDescarga): string {
  const cabecera = respuesta.headers.get('Content-Disposition');
  const dado = cabecera?.match(/filename="?([^";]+)"?/i)?.[1];
  if (dado) return dado;
  return formato === 'xml' ? `${numeroCompleto}.xml` : `R-${numeroCompleto}.zip`;
}

/** Entrega un Blob al navegador como descarga: enlace temporal con `download`. */
export function guardar(blob: Blob, nombre: string) {
  const url = URL.createObjectURL(blob);
  const enlace = document.createElement('a');
  enlace.href = url;
  enlace.download = nombre;
  document.body.append(enlace);
  enlace.click();
  enlace.remove();
  URL.revokeObjectURL(url);
}

/**
 * XML y CDR (ADMIN y DUENO). Un `<a href>` directo no lleva el token (vive en memoria, no en cookie):
 * se pide con el cliente autenticado, se convierte en Blob y se descarga.
 */
export function useDescargar() {
  return useMutation({
    mutationFn: async (solicitud: SolicitudDeDescarga) => {
      const params = { path: { id: solicitud.id } };
      const resultado =
        solicitud.formato === 'xml'
          ? await clienteApi().GET('/api/v1/comprobantes/{id}/xml', { params, parseAs: 'blob' })
          : await clienteApi().GET('/api/v1/comprobantes/{id}/cdr', { params, parseAs: 'blob' });
      const blob: Blob = exigir(resultado);
      guardar(blob, nombreDeArchivo(resultado.response, solicitud));
    },
  });
}
