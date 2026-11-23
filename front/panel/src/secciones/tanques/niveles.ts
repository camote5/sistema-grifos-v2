/*
 * Capacidad y niveles de un tanque: lo que se escribe es TEXTO decimal (hasta 9 enteros y 3 decimales, como
 * `DECIMAL(12,3)` de la API) y se compara como entero de milésimas, sin `parseFloat` ni `number`.
 */

const SIN_MILES = /^\d{1,3}(,\d{3})+(\.\d+)?$/;
const FORMATO = /^\d{1,9}(\.\d{1,3})?$/;

export const MENSAJE_DE_NIVELES = 'El nivel crítico debe ser menor que el mínimo, y el mínimo menor que la capacidad.';

/** Lo escrito, listo para enviar: sin espacios y con punto decimal (acepta la coma). Sigue siendo texto. */
export function nivelComoTexto(texto: string): string {
  return texto.trim().replace(',', '.');
}

/** `"2500.5"` -> `2500500n`. Solo para textos que ya pasaron el formato. */
export function milesimas(texto: string): bigint {
  const [enteros = '0', fraccion = ''] = nivelComoTexto(texto).split('.');
  return BigInt(enteros + fraccion.padEnd(3, '0'));
}

/** ¿Los dos textos decimales valen lo mismo (`10000` y `10000.000`)? */
export function mismoNivel(a: string, b: string): boolean {
  return milesimas(a) === milesimas(b);
}

/** El formato de un solo valor: `nombre` es lo que se nombra en el mensaje («el nivel mínimo»). `null` si es válido. */
export function validarNivel(texto: string, nombre: string): string | null {
  if (SIN_MILES.test(texto.trim())) return `Escribe ${nombre} sin separador de miles, por ejemplo 2500.5`;
  if (FORMATO.test(nivelComoTexto(texto))) return null;
  return `Escribe ${nombre} con números y hasta 3 decimales, por ejemplo 2500.5`;
}

/**
 * La regla de Django y de la API: crítico < mínimo < capacidad (y capacidad mayor que 0). Devuelve el
 * mensaje o `null`. Un valor mal escrito (`1e4`, vacío, `10,000`) da su propio mensaje antes de comparar.
 */
export function validarNiveles(capacidad: string, minimo: string, critico: string): string | null {
  const formato =
    validarNivel(capacidad, 'la capacidad') ?? validarNivel(minimo, 'el nivel mínimo') ?? validarNivel(critico, 'el nivel crítico');
  if (formato !== null) return formato;
  if (milesimas(capacidad) <= 0n) return 'La capacidad debe ser mayor que 0';
  return milesimas(critico) < milesimas(minimo) && milesimas(minimo) < milesimas(capacidad) ? null : MENSAJE_DE_NIVELES;
}
