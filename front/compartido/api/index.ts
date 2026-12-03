// Tipos de la API generados desde openapi (ver `pnpm tipos`).
export type { paths, components } from './esquema';
export { crearClienteApi, crearFetchConSesion, leerSiguiente } from './cliente';
export { crearAsistente, TURNOS_DE_MEMORIA } from './asistente';
export { crearArchivos, nombreDeDescarga } from './archivos';
export type { BloqueDeRespuesta, ContextoDeTurno, PaginaDeHistorial, PendienteDelAsistente, PendientesDelAsistente, RespuestaAsistente, RevisionDeAvisos, SugerenciaDelAsistente, TurnoAnterior, TurnoGuardado } from './asistente';
export type { FuenteDeToken, OpcionesCliente } from './cliente';
export { ErrorDeApi, exigir } from './errores';
export type { VentaParecida } from './errores';
export { claves } from './claves';
export type { FiltrosCajas, FiltrosComprobantes, FiltrosHistorial, FiltrosProductos } from './claves';
