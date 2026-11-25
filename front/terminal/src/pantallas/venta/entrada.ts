/*
 * Lo que el operador escribe con el teclado de monto, como texto. Las reglas son las del prototipo (Main): un solo
 * punto, 2 decimales en soles y 3 en volumen, 7 dígitos como máximo y el «0» inicial se reemplaza. No hay
 * aritmética: «es mayor que cero» se lee de las cifras, sin convertir a número.
 */
export type Tecla = '0' | '1' | '2' | '3' | '4' | '5' | '6' | '7' | '8' | '9' | '.' | 'borrar';
export type ModoDeMonto = 'S' | 'V';

const MAXIMO_DE_DIGITOS = 7;
const decimalesDe = (modo: ModoDeMonto) => (modo === 'S' ? 2 : 3);

export function pulsar(entrada: string, tecla: Tecla, modo: ModoDeMonto): string {
  if (tecla === 'borrar') return entrada.slice(0, -1);
  if (tecla === '.') return entrada.includes('.') ? entrada : `${entrada || '0'}.`;
  const punto = entrada.indexOf('.');
  if (punto >= 0 && entrada.length - punto - 1 >= decimalesDe(modo)) return entrada;
  if (entrada.replace('.', '').length >= MAXIMO_DE_DIGITOS) return entrada;
  return (entrada === '0' ? '' : entrada) + tecla;
}

/** Hay algo que cobrar: solo cifras con un punto como mucho, con los decimales del modo y alguna cifra distinta de cero. */
export function esValida(entrada: string, modo: ModoDeMonto): boolean {
  const partes = /^(\d*)(?:\.(\d*))?$/.exec(entrada);
  if (!partes) return false;
  return (partes[2] ?? '').length <= decimalesDe(modo) && /[1-9]/.test(entrada);
}
