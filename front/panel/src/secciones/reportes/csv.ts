import { decimal } from '../../componentes/texto';
import type { Reporte, VolumenDeReporte } from '../../consultas/useReporte';
import { celda, texto } from '../comprobantes/csvDelDia';

const BOM = '﻿';
const SALTO = '\r\n';

const SIMBOLOS: Record<string, string> = { GAL: 'gal', L: 'L', M3: 'm³', UND: 'und' };
const simbolo = (unidad: string | null | undefined) => SIMBOLOS[unidad ?? 'GAL'] ?? unidad ?? '';

const numero = (valor: number | null | undefined) => decimal(valor) ?? '';

/** Una línea: cada celda escapada (comillas y comas) y sin que una hoja de cálculo tome un texto por fórmula. */
const linea = (...celdas: string[]): string => celdas.map(celda).join(',');

/** Volumen de un operador en la unidad pedida; sin desglose, sus galones cuentan como `GAL`. */
function volumenPorUnidad(
  volumenes: ReadonlyArray<VolumenDeReporte> | null | undefined,
  galones: number | null | undefined,
): Record<string, string> {
  const lista = volumenes && volumenes.length > 0 ? volumenes : [{ unidad: 'GAL', cantidad: galones }];
  return Object.fromEntries(lista.map((v) => [v.unidad ?? 'GAL', numero(v.cantidad)]));
}

/**
 * CSV del reporte con las mismas filas y columnas que el `_csv` de Django: BOM para que Excel respete
 * las tildes, una columna numérica por unidad (gal, L, m³: no se suman entre sí) y campos con coma o
 * comillas entre comillas. Las cifras van como el texto decimal exacto de la API, sin aritmética.
 */
export function reporteACsv(reporte: Reporte): string {
  const { periodo, ventas } = reporte;
  const filas: string[] = [
    linea('Reporte', texto(periodo.tipo), texto(periodo.clave), texto(periodo.estacionCodigo ?? undefined) || 'Todas las estaciones'),
    '',
    linea('Ventas', 'Anuladas', 'Total', 'Gravada', 'IGV'),
    linea(String(ventas.cantidad), String(ventas.anuladas), numero(ventas.total), numero(ventas.gravada), numero(ventas.igv)),
    '',
    linea('Medio de pago', 'Monto'),
    ...Object.entries(ventas.porMedioDePago ?? {}).map(([medio, monto]) => linea(texto(medio), numero(monto))),
    '',
    linea('Combustible', 'Cantidad', 'Unidad', 'Importe'),
    ...(reporte.combustible.porProducto ?? []).map((p) =>
      linea(texto(p.nombre), numero(p.galones), simbolo(p.unidad), numero(p.importe)),
    ),
    '',
    linea('Operador', 'Ventas', 'Total', 'gal', 'L', 'm³', 'Terminales'),
    ...(reporte.operadores ?? []).map((o) => {
      const porUnidad = volumenPorUnidad(o.volumenes, o.galones);
      return linea(
        texto(o.nombre),
        String(o.ventas),
        numero(o.total),
        porUnidad['GAL'] ?? '',
        porUnidad['L'] ?? '',
        porUnidad['M3'] ?? '',
        texto((o.terminales ?? []).join(' ')),
      );
    }),
    '',
    linea('Caja', 'Operador', 'Turno', 'Esperado', 'Contado', 'Diferencia'),
    ...(reporte.cajas.cierres ?? []).map((c) =>
      linea(String(c.cajaId ?? ''), texto(c.operador ?? undefined), texto(c.turno ?? undefined), numero(c.esperado), numero(c.contado), numero(c.diferencia)),
    ),
  ];
  return BOM + filas.join(SALTO) + SALTO;
}
