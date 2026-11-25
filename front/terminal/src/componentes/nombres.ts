/** La isla como la dice el piso: «I-03» → «3». */
export const islaCorta = (codigo: string) => codigo.replace(/^I-0*/, '') || codigo;

/** Las iniciales de un nombre (hasta dos): «Rosa Paz» → «RP». */
export const iniciales = (nombre: string) =>
  nombre
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((parte) => parte[0]!.toUpperCase())
    .join('');
