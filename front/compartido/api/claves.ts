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

export type FiltrosProductos = {
  tipo?: 'COMBUSTIBLE' | 'TIENDA';
  soloActivos?: boolean;
};

export type FiltrosHistorial = {
  entidad?: string;
  limite?: number;
};

/** Fábricas de claves de TanStack Query; `todo()` es el prefijo para invalidar un grupo. */
export const claves = {
  estaciones: {
    todo: () => ['estaciones'] as const,
    /** Solo las activas: el selector de estación de las secciones. */
    lista: () => ['estaciones', 'lista'] as const,
    /** Todas, también las inactivas: la sección Estaciones. */
    completa: () => ['estaciones', 'completa'] as const,
    una: (id: number) => ['estaciones', 'una', id] as const,
  },
  empresa: {
    una: () => ['empresa'] as const,
  },
  terminales: {
    todo: () => ['terminales'] as const,
    lista: (estacionId?: number) => ['terminales', 'lista', estacionId] as const,
    una: (id: number) => ['terminales', 'una', id] as const,
    equipos: (id: number) => ['terminales', 'equipos', id] as const,
    sesiones: (id: number, desde?: string, hasta?: string) => ['terminales', 'sesiones', id, desde, hasta] as const,
  },
  solicitudes: {
    todo: () => ['solicitudes'] as const,
    /** Ingresos de operadores que esperan aprobación. */
    ingresos: () => ['solicitudes', 'ingresos'] as const,
    /** Equipos que piden activarse como terminal. */
    equipos: () => ['solicitudes', 'equipos'] as const,
  },
  historial: {
    lista: (filtros: FiltrosHistorial) => ['historial', 'lista', filtros] as const,
  },
  cajas: {
    todo: () => ['cajas'] as const,
    lista: (filtros: FiltrosCajas) => ['cajas', 'lista', filtros] as const,
    una: (id: number) => ['cajas', 'una', id] as const,
  },
  islas: {
    todo: () => ['islas'] as const,
    lista: (estacionId?: number) => ['islas', 'lista', estacionId] as const,
  },
  ramales: {
    todo: () => ['ramales'] as const,
    /** Ramales sin manguera: los que se pueden asignar o reasignar. */
    libres: (estacionId?: number) => ['ramales', 'libres', estacionId] as const,
  },
  tanques: {
    todo: () => ['tanques'] as const,
    lista: (estacionId?: number) => ['tanques', 'lista', estacionId] as const,
    uno: (id: number) => ['tanques', 'uno', id] as const,
  },
  productos: {
    todo: () => ['productos'] as const,
    lista: (filtros: FiltrosProductos) => ['productos', 'lista', filtros] as const,
    uno: (id: number) => ['productos', 'uno', id] as const,
    catalogo: () => ['productos', 'catalogo'] as const,
    precios: (id: number) => ['productos', 'precios', id] as const,
    preciosPorEstacion: (id: number) => ['productos', 'preciosPorEstacion', id] as const,
  },
  reportes: {
    uno: (tipo: 'diario' | 'semanal' | 'mensual', clave?: string, estacionId?: number) =>
      ['reportes', tipo, clave, estacionId] as const,
  },
  personal: {
    todo: () => ['personal'] as const,
    trabajadores: (q: string) => ['personal', 'trabajadores', q] as const,
    trabajador: (id: number) => ['personal', 'trabajador', id] as const,
    usuarios: () => ['personal', 'usuarios'] as const,
    usuario: (id: number) => ['personal', 'usuario', id] as const,
    resumen: (desde: string, hasta: string) => ['personal', 'resumen', desde, hasta] as const,
    jornadas: (trabajadorId: number, desde: string, hasta: string) =>
      ['personal', 'jornadas', trabajadorId, desde, hasta] as const,
    anomalias: (desde: string, hasta: string) => ['personal', 'anomalias', desde, hasta] as const,
    contratos: (trabajadorId: number) => ['personal', 'contratos', trabajadorId] as const,
    historialLaboral: (trabajadorId: number) => ['personal', 'historial-laboral', trabajadorId] as const,
  },
  programacion: {
    todo: () => ['programacion'] as const,
    /** La cuadrícula de una semana (lunes a domingo); también sirve para el horario de 7 días de la ficha. */
    semana: (desde: string, hasta: string) => ['programacion', 'semana', desde, hasta] as const,
    turnos: () => ['programacion', 'turnos'] as const,
  },
  monitoreo: {
    estaciones: () => ['monitoreo', 'estaciones'] as const,
  },
  clientes: {
    /** Todo lo de los clientes y sus líneas de crédito: lo que invalida cualquier pago, cambio de línea o edición. */
    todo: () => ['clientes'] as const,
    lista: (q: string) => ['clientes', 'lista', q] as const,
    uno: (id: number) => ['clientes', 'uno', id] as const,
    linea: (id: number) => ['clientes', 'linea', id] as const,
    periodos: (id: number) => ['clientes', 'periodos', id] as const,
    /** El estado de cuenta de un mes (`AAAA-MM`); sin mes, el actual. */
    cuenta: (id: number, mes: string | undefined) => ['clientes', 'cuenta', id, mes] as const,
    unidades: (id: number) => ['clientes', 'unidades', id] as const,
  },
  comprobantes: {
    todo: () => ['comprobantes'] as const,
    lista: (filtros: FiltrosComprobantes) => ['comprobantes', 'lista', filtros] as const,
    /** Todos los comprobantes de un día (sin `limite`): conteos, título, pie y CSV. No es la lista paginada. */
    delDia: (fecha: string, estacionId?: number) => ['comprobantes', 'delDia', fecha, estacionId] as const,
    envios: (estacionId?: number) => ['comprobantes', 'envios', estacionId] as const,
  },
};
