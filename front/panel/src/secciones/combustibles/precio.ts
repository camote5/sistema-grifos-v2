/*
 * El precio que se escribe es TEXTO decimal (hasta 6 enteros y 2 decimales, mayor que 0) y se envía como
 * texto con dos decimales: nunca pasa por `parseFloat` ni por `number`.
 */

const SIN_MILES = /^\d{1,3}(,\d{3})+(\.\d+)?$/;
const FORMATO = /^\d{1,6}(\.\d{1,2})?$/;

const MENSAJE_PRECIO = 'Escribe el precio con números, por ejemplo 16.90';

/** Lo escrito sin espacios y con punto decimal (acepta la coma). Sigue siendo texto. */
function limpiar(texto: string): string {
  return texto.trim().replace(',', '.');
}

/** El mensaje de error del precio escrito, o `null` si es válido (`16,9` y `16.90` lo son; `0`, vacío y `16.905` no). */
export function validarPrecio(texto: string): string | null {
  if (SIN_MILES.test(texto.trim())) return 'Escribe el precio sin separador de miles, por ejemplo 1500.50';
  const limpio = limpiar(texto);
  if (!FORMATO.test(limpio)) {
    return /^\d+(\.\d+)?$/.test(limpio) ? 'Hasta 6 enteros y 2 decimales' : MENSAJE_PRECIO;
  }
  return /[1-9]/.test(limpio) ? null : 'El precio debe ser mayor que 0';
}

/** `"16,9"` -> `"16.90"`: el texto que se envía. Solo para un precio que ya pasó `validarPrecio`. */
export function precioComoTexto(texto: string): string {
  const [enteros = '0', decimales = ''] = limpiar(texto).split('.');
  return `${enteros}.${decimales.padEnd(2, '0')}`;
}
