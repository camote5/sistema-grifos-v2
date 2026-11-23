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
