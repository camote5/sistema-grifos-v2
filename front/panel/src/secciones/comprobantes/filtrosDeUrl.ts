import type { FiltrosComprobantes } from '@grifo/compartido/api';

/** Los filtros tal como los muestra el formulario: texto, vacío = sin filtrar. */
export type FiltrosDeLista = { fecha: string; estado: string; tipo: string; numero: string };

/** Hoy en Lima como `AAAA-MM-DD` (el formato `en-CA` ya es ese). */
export function hoyEnLima(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Lima' }).format(new Date());
}

/** Lee los filtros de la URL; sin `fecha`, hoy en Lima. */
export function leerFiltros(parametros: URLSearchParams): FiltrosDeLista {
  return {
    fecha: parametros.get('fecha') || hoyEnLima(),
    estado: parametros.get('estado') ?? '',
    tipo: parametros.get('tipo') ?? '',
    numero: parametros.get('numero')?.trim() ?? '',
  };
}

/** Filtros para la consulta: solo los que tienen valor (la clave de TanStack Query no lleva vacíos). */
export function paraConsulta(f: FiltrosDeLista, estacionId?: number): FiltrosComprobantes {
  return {
    fecha: f.fecha,
    ...(estacionId !== undefined && { estacionId }),
    ...(f.estado !== '' && { estado: f.estado }),
    ...(f.tipo !== '' && { tipo: f.tipo }),
    ...(f.numero !== '' && { numero: f.numero }),
  };
}

export const ESTADOS = ['PENDIENTE', 'ENVIADO', 'ACEPTADO', 'OBSERVADO', 'RECHAZADO', 'ANULADO'] as const;

/** Códigos de `TipoComprobante` (catálogo 01 de SUNAT). */
export const TIPOS = [
  { codigo: '03', nombre: 'Boleta' },
  { codigo: '01', nombre: 'Factura' },
  { codigo: '07', nombre: 'Nota de crédito' },
] as const;
