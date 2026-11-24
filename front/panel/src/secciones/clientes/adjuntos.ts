/** Documentos firmados: PDF, JPG o PNG de hasta 5 MB (lo mismo que acepta la API, que lo vuelve a validar). */
export const MAXIMO_DE_ADJUNTO = 5 * 1024 * 1024;
export const AYUDA_DE_ADJUNTOS = 'PDF, JPG o PNG de hasta 5 MB.';
export const ACEPTA = '.pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png';

const EXTENSIONES = /\.(pdf|jpe?g|png)$/i;
const TIPOS = ['application/pdf', 'image/jpeg', 'image/png'];

/**
 * Revisa todos los archivos antes de subir ninguno: el tipo (extensión y, si el navegador lo informa, el tipo
 * de contenido) y el tamaño. Devuelve el primer mensaje o `null` si todos sirven.
 */
export function validarAdjuntos(archivos: ReadonlyArray<File>): string | null {
  for (const archivo of archivos) {
    if (!EXTENSIONES.test(archivo.name) || (archivo.type !== '' && !TIPOS.includes(archivo.type))) {
      return `«${archivo.name}» no es PDF, JPG ni PNG: solo se adjuntan esos tipos.`;
    }
    if (archivo.size > MAXIMO_DE_ADJUNTO) return `«${archivo.name}» pesa más de 5 MB: el máximo es 5 MB.`;
  }
  return null;
}
