export type FiltrosComprobantes = {
  fecha?: string;
  estado?: string;
  tipo?: string;
  numero?: string;
  estacionId?: number;
};

export type FiltrosCajas = {
  estado: 'ENTREGADO' | 'ABIERTO' | 'CERRADO';
  fecha?: string;
  estacionId?: number;
};

/** Fábricas de claves de TanStack Query; `todo()` es el prefijo para invalidar un grupo. */
export const claves = {
  estaciones: {
    lista: () => ['estaciones', 'lista'] as const,
  },
  cajas: {
    todo: () => ['cajas'] as const,
    lista: (filtros: FiltrosCajas) => ['cajas', 'lista', filtros] as const,
    una: (id: number) => ['cajas', 'una', id] as const,
  },
  reportes: {
    uno: (tipo: 'diario' | 'semanal' | 'mensual', clave?: string, estacionId?: number) =>
      ['reportes', tipo, clave, estacionId] as const,
  },
  monitoreo: {
    estaciones: () => ['monitoreo', 'estaciones'] as const,
  },
  comprobantes: {
    todo: () => ['comprobantes'] as const,
    lista: (filtros: FiltrosComprobantes) => ['comprobantes', 'lista', filtros] as const,
    /** Todos los comprobantes de un día (sin `limite`): conteos, título, pie y CSV. No es la lista paginada. */
    delDia: (fecha: string, estacionId?: number) => ['comprobantes', 'delDia', fecha, estacionId] as const,
    envios: (estacionId?: number) => ['comprobantes', 'envios', estacionId] as const,
  },
};
