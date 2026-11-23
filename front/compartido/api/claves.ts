export type FiltrosComprobantes = {
  fecha?: string;
  estado?: string;
  tipo?: string;
  numero?: string;
  estacionId?: number;
};

/** Fábricas de claves de TanStack Query; `todo()` es el prefijo para invalidar un grupo. */
export const claves = {
  monitoreo: {
    estaciones: () => ['monitoreo', 'estaciones'] as const,
  },
  comprobantes: {
    todo: () => ['comprobantes'] as const,
    lista: (filtros: FiltrosComprobantes) => ['comprobantes', 'lista', filtros] as const,
    /** Todos los comprobantes de un día (sin `limite`): conteos, título, pie y CSV. No es la lista paginada. */
    delDia: (fecha: string) => ['comprobantes', 'delDia', fecha] as const,
    envios: (estacionId?: number) => ['comprobantes', 'envios', estacionId] as const,
  },
};
