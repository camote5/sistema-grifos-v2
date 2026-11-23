// Decimales en texto plano, con 20 dígitos de fracción como máximo y sin separador de miles.
const PLANO = new Intl.NumberFormat('en-US', { useGrouping: false, maximumFractionDigits: 20 });

/**
 * La API manda montos y volúmenes como números JSON (el esquema los tipa `number`). Los formateadores
 * compartidos reciben texto decimal, así que aquí se pasa el número a su texto plano: nunca notación
 * científica (`1e-7` -> `"0.0000001"`) y sin aritmética con el valor. Ausente o no finito -> `null`.
 */
export function decimal(valor: number | string | null | undefined): string | null {
  if (valor === null || valor === undefined) return null;
  if (typeof valor === 'string') return valor.trim() === '' ? null : valor;
  if (!Number.isFinite(valor)) return null;
  return valor === 0 ? '0' : PLANO.format(valor);
}

/** `EFECTIVO` -> `Efectivo`. */
export function etiqueta(codigo: string | undefined): string {
  if (!codigo) return '';
  return codigo.charAt(0).toUpperCase() + codigo.slice(1).toLowerCase().replaceAll('_', ' ');
}

export const SIN_DATO = 'Sin dato';
