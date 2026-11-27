import type { ResumenDeTrabajador } from '../../consultas/usePersonal';

type Tono = 'gris' | 'verde' | 'ambar' | 'rojo' | 'azul';

const CALIFICACIONES: Readonly<Record<string, { texto: string; tono: Tono }>> = {
  DESTACADO: { texto: 'Puntual y destacado', tono: 'verde' },
  CON_OBSERVACIONES: { texto: 'Con observaciones', tono: 'ambar' },
  EN_RIESGO: { texto: 'En riesgo', tono: 'rojo' },
};

export function calificacion(codigo: string | undefined): { texto: string; tono: Tono } {
  return CALIFICACIONES[codigo ?? ''] ?? { texto: codigo ?? '', tono: 'gris' };
}

const ROLES: Readonly<Record<string, string>> = {
  OPERADOR: 'Operador',
  ADMIN: 'Administrador',
  DUENO: 'Dueño',
  REPORTES: 'Servicio IA',
};

export const textoDelRol = (rol: string | undefined): string => ROLES[rol ?? ''] ?? rol ?? '';

/** Los roles que se pueden elegir al crear o editar una cuenta (como `ROLES` de Django). */
export const ROLES_DE_CUENTA: ReadonlyArray<{ valor: string; nombre: string }> = [
  { valor: 'OPERADOR', nombre: 'Operador de playa' },
  { valor: 'ADMIN', nombre: 'Administrador' },
  { valor: 'DUENO', nombre: 'Dueño' },
  { valor: 'REPORTES', nombre: 'Servicio de reportes (IA)' },
];

/** Los minutos que manda la API como «8 h 12 min»; solo se parte el entero, no se calcula nada con él. */
export function duracion(minutos: number | null | undefined): string {
  if (minutos == null) return '';
  return `${Math.trunc(minutos / 60)} h ${minutos % 60} min`;
}

/** El estado de hoy según el resumen de hoy: la API ya contó días faltados, trabajados y programados. */
export function estadoDeHoy(fila: ResumenDeTrabajador | undefined): { texto: string; tono: Tono } | undefined {
  if (fila === undefined) return undefined;
  if ((fila.diasFaltados ?? 0) > 0) return { texto: 'Falta', tono: 'rojo' };
  if ((fila.diasTrabajados ?? 0) > 0) return { texto: 'Con jornada', tono: 'azul' };
  return { texto: (fila.diasProgramados ?? 0) > 0 ? 'Programado' : 'Descanso', tono: 'gris' };
}

/** Tipos de contrato (4.24) en el orden del formulario; la planilla sale del tipo. */
export const TIPOS_DE_CONTRATO: ReadonlyArray<{ valor: string; nombre: string; fin: 'prohibida' | 'opcional' | 'obligatoria'; planilla: string }> = [
  { valor: 'INDETERMINADO', nombre: 'Plazo indeterminado', fin: 'prohibida', planilla: 'PLANILLA' },
  { valor: 'PLAZO_FIJO', nombre: 'Plazo fijo', fin: 'obligatoria', planilla: 'PLANILLA' },
  { valor: 'TIEMPO_PARCIAL', nombre: 'Tiempo parcial', fin: 'opcional', planilla: 'PLANILLA' },
  { valor: 'LOCACION_SERVICIOS', nombre: 'Locación de servicios', fin: 'obligatoria', planilla: 'RECIBO_HONORARIOS' },
  { valor: 'PRACTICAS', nombre: 'Prácticas', fin: 'obligatoria', planilla: 'CONVENIO_FORMATIVO' },
];

export const tipoDeContrato = (codigo: string | undefined): string =>
  TIPOS_DE_CONTRATO.find((t) => t.valor === codigo)?.nombre ?? codigo ?? '';

const PLANILLAS: Readonly<Record<string, { corto: string; largo: string }>> = {
  PLANILLA: { corto: 'En planilla', largo: 'sí, en planilla' },
  RECIBO_HONORARIOS: { corto: 'Recibo por honorarios', largo: 'no, recibo por honorarios' },
  CONVENIO_FORMATIVO: { corto: 'Convenio de prácticas', largo: 'no, convenio de prácticas' },
};

export const planilla = (codigo: string | undefined): { corto: string; largo: string } =>
  PLANILLAS[codigo ?? ''] ?? { corto: codigo ?? '', largo: codigo ?? '' };

const ESTADOS_DE_CONTRATO: Readonly<Record<string, { texto: string; tono: Tono }>> = {
  VIGENTE: { texto: 'Vigente', tono: 'verde' },
  FUTURO: { texto: 'Por empezar', tono: 'azul' },
  VENCIDO: { texto: 'Vencido', tono: 'gris' },
  TERMINADO: { texto: 'Terminado', tono: 'gris' },
  ANULADO: { texto: 'Anulado', tono: 'gris' },
};

/** «Vence hoy», «Vence en 1 día», «Vence en 17 días». */
export const textoDeVencimiento = (dias: number): string =>
  dias === 0 ? 'Vence hoy' : `Vence en ${dias} ${dias === 1 ? 'día' : 'días'}`;

export const estadoDeContrato = (codigo: string | undefined): { texto: string; tono: Tono } =>
  ESTADOS_DE_CONTRATO[codigo ?? ''] ?? { texto: codigo ?? '', tono: 'gris' };
