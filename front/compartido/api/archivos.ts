import { crearFetchConSesion } from './cliente';
import type { FuenteDeToken, OpcionesCliente } from './cliente';
import { exigir } from './errores';

/**
 * El nombre de archivo de `Content-Disposition`: `filename*` (UTF-8, RFC 6266) si viene y se puede
 * decodificar, si no `filename` (con o sin comillas); sin cabecera utilizable, el nombre de respaldo.
 */
export function nombreDeDescarga(cabecera: string | null, respaldo: string): string {
  if (cabecera === null) return respaldo;
  const codificado = /filename\*\s*=\s*UTF-8''([^;]+)/i.exec(cabecera)?.[1];
  if (codificado !== undefined) {
    try {
      return decodeURIComponent(codificado.trim());
    } catch {
      // Codificación rota: se prueba con `filename`.
    }
  }
  // Entre comillas, Spring escapa `"` y `\`: se aceptan los pares `\x` y luego se desescapan.
  const simple = /filename\s*=\s*(?:"((?:[^"\\]|\\.)*)"|([^;]+))/i.exec(cabecera);
  const nombre = (simple?.[1]?.replace(/\\(.)/g, '$1') ?? simple?.[2])?.trim();
  return nombre === undefined || nombre === '' ? respaldo : nombre;
}

/**
 * Subidas `multipart/form-data` y descargas de archivos con el mismo `fetch` con sesión que el cliente
 * tipado (token, cabecera de navegador y renovación ante un 401). No fija `Content-Type`: el navegador
 * pone el `boundary` del FormData. Un rechazo de la API (ProblemDetail) llega como `ErrorDeApi`.
 */
export function crearArchivos(sesion: FuenteDeToken, opciones: OpcionesCliente = {}) {
  const enviar = crearFetchConSesion(sesion, opciones);
  const base = opciones.base ?? '';
  return {
    /** Sube un archivo en la parte `archivo` y devuelve el JSON de la respuesta. */
    async subir<T>(ruta: string, archivo: File): Promise<T> {
      const cuerpo = new FormData();
      cuerpo.append('archivo', archivo);
      const response = await enviar(new Request(`${base}${ruta}`, { method: 'POST', headers: { Accept: 'application/json' }, body: cuerpo }));
      const json: unknown = await response.json().catch(() => undefined);
      return exigir<T>(response.ok ? { data: json as T, response } : { error: json, response });
    },
    /** Baja un archivo como Blob con el nombre que manda la API; `respaldo` si no manda ninguno. */
    async descargar(ruta: string, respaldo: string): Promise<{ blob: Blob; nombre: string }> {
      const response = await enviar(new Request(`${base}${ruta}`, { method: 'GET' }));
      if (!response.ok) {
        const json: unknown = await response.json().catch(() => undefined);
        return exigir<never>({ error: json, response });
      }
      return { blob: await response.blob(), nombre: nombreDeDescarga(response.headers.get('Content-Disposition'), respaldo) };
    },
  };
}
