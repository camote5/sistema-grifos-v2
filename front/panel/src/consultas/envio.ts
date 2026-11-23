/**
 * El documento OpenAPI tipa BigDecimal como `number`, pero lo que la persona escribió viaja como TEXTO
 * decimal (`"16.90"`): exacto, sin pasar por `number` (frontend.md §1.10). Solo cambia el tipo, no el valor.
 */
export function comoDecimalDeApi(texto: string): number {
  return texto as unknown as number;
}
