// Celdas de CSV compartidas por los reportes y los comprobantes del día.

/** Texto libre: una celda que empieza con `= + - @` la tomaría una hoja de cálculo por fórmula. */
export function texto(valor: string | undefined): string {
  const limpio = valor ?? '';
  return /^[=+\-@\t\r]/.test(limpio) ? `'${limpio}` : limpio;
}

export function celda(valor: string): string {
  return /[",\r\n]/.test(valor) ? `"${valor.replaceAll('"', '""')}"` : valor;
}
