/*
 * Montos que escribe el operador: se validan como texto y se envían como texto; el front no hace aritmética de
 * dinero (la API calcula). Aquí viven los dos únicos puntos donde un texto decimal toca los tipos generados.
 */

/**
 * Lo que escribió el operador (con coma o punto) como texto decimal con exactamente `decimales` decimales
 * («150,5» -> «150.50»), o `null` si no es un monto válido (letras, signo, demasiados decimales o más de 7 enteros).
 */
export function normalizarMonto(texto: string, decimales = 2): string | null {
  const limpio = texto.trim().replace(',', '.');
  const partes = /^(\d{1,7})(?:\.(\d*))?$/.exec(limpio);
  if (!partes) return null;
  const fraccion = partes[2] ?? '';
  if (fraccion.length > decimales) return null;
  return decimales === 0 ? partes[1]! : `${partes[1]}.${fraccion.padEnd(decimales, '0')}`;
}

/**
 * Los tipos generados declaran `number` para los `BigDecimal` de la API; el cuerpo se envía como texto decimal para
 * no perder cifras (Jackson lo lee exacto). Es el único cast: se hace aquí, a la vista.
 */
export function comoDecimal(texto: string): number {
  return texto as unknown as number;
}
