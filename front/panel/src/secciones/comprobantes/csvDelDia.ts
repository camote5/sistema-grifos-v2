import { decimal, etiqueta, horaDeLima } from '../../componentes/texto';
import type { Comprobante } from '../../consultas/useComprobantes';

const BOM = '\uFEFF';
const SALTO = '\r\n';
const COLUMNAS = ['Número', 'Fecha', 'Tipo', 'Cliente', 'Documento', 'Total', 'Estado'];

// `en-CA` da `AAAA-MM-DD`; con la hora de Lima sale la fecha del comprobante tal como se ve en pantalla.
const diaDeLima = new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Lima' });

function fecha(iso: string | undefined): string {
  if (!iso || Number.isNaN(new Date(iso).getTime())) return '';
  return `${diaDeLima.format(new Date(iso))} ${horaDeLima(iso)}`;
}

/** Texto libre: una celda que empieza con `= + - @` la tomaría una hoja de cálculo por fórmula. */
export function texto(valor: string | undefined): string {
  const limpio = valor ?? '';
  return /^[=+\-@\t\r]/.test(limpio) ? `'${limpio}` : limpio;
}

export function celda(valor: string): string {
  return /[",\r\n]/.test(valor) ? `"${valor.replaceAll('"', '""')}"` : valor;
}

/**
 * CSV de los comprobantes del día (UTF-8 con BOM para que Excel respete las tildes). El total va como
 * el texto decimal exacto de `decimal()`, sin aritmética ni redondeo.
 */
export function comprobantesACsv(lista: ReadonlyArray<Comprobante>): string {
  const filas = lista.map((c) =>
    [
      texto(c.numeroCompleto),
      fecha(c.fechaEmision),
      texto(c.tipoDescripcion ?? c.tipo),
      texto(c.clienteNombre),
      texto(c.clienteNumeroDocumento),
      decimal(c.total) ?? '',
      etiqueta(c.estado),
    ]
      .map(celda)
      .join(','),
  );
  return BOM + [COLUMNAS.join(','), ...filas].join(SALTO) + SALTO;
}
