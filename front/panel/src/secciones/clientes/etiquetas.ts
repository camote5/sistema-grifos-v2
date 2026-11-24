import { formatoSoles } from '@grifo/compartido/ui';
import { SIN_DATO, decimal, etiqueta } from '../../componentes/texto';

type Tono = 'gris' | 'verde' | 'ambar' | 'rojo' | 'azul';

export const ESTADOS_DE_LINEA = [
  { codigo: 'ACTIVA', nombre: 'Activa' },
  { codigo: 'SUSPENDIDA', nombre: 'Suspendida' },
  { codigo: 'DESHABILITADA', nombre: 'Deshabilitada' },
] as const;

export function tonoDeLinea(estado: string | undefined): Tono {
  return estado === 'ACTIVA' ? 'verde' : estado === 'SUSPENDIDA' ? 'ambar' : 'rojo';
}

/** Estado de un mes de la línea: PAGADO, PARCIAL o pendiente. */
export function datosDelMes(estado: string | undefined): { tono: Tono; texto: string } {
  if (estado === 'PAGADO') return { tono: 'verde', texto: 'Pagado' };
  if (estado === 'PARCIAL') return { tono: 'ambar', texto: 'Parcialmente pagado' };
  return { tono: 'rojo', texto: 'Pendiente' };
}

/** Un monto de la API como texto («S/ 5,000.00»); si falta, «Sin dato». Sin aritmética. */
export function soles(valor: number | null | undefined): string {
  const texto = decimal(valor);
  return texto === null ? SIN_DATO : formatoSoles(texto);
}

export const nombreDeEstado = etiqueta;

/** Los medios de pago y de devolución que acepta la API. */
export const MEDIOS = [
  { codigo: 'EFECTIVO', nombre: 'Efectivo' },
  { codigo: 'TRANSFERENCIA', nombre: 'Transferencia' },
  { codigo: 'DEPOSITO', nombre: 'Depósito' },
  { codigo: 'TARJETA', nombre: 'Tarjeta' },
  { codigo: 'BILLETERA', nombre: 'Billetera digital' },
] as const;

/** `2026-11-01` -> `2026-11`. */
export const mesDe = (fecha: string | null | undefined): string | undefined => (fecha == null ? undefined : fecha.slice(0, 7));

export const MES = /^\d{4}-(0[1-9]|1[0-2])$/;
