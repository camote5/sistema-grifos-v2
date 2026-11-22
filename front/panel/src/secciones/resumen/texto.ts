/**
 * La API manda montos y volúmenes como texto decimal, pero el esquema generado los tipa `number`.
 * Se pasa siempre a texto para los formateadores compartidos; nunca se hace aritmética con ellos.
 */
export function decimal(valor: number | string | null | undefined): string {
  return valor === null || valor === undefined ? '0' : String(valor);
}

/** `EFECTIVO` -> `Efectivo`. */
export function etiqueta(codigo: string | undefined): string {
  if (!codigo) return '';
  return codigo.charAt(0).toUpperCase() + codigo.slice(1).toLowerCase().replaceAll('_', ' ');
}
