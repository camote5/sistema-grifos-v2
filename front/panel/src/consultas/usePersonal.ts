import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { clienteApi } from './cliente';

type Esquemas = components['schemas'];
export type Trabajador = Esquemas['TrabajadorResponse'];
export type Cuenta = Esquemas['UsuarioDetalle'];
export type ResumenDeTrabajador = Esquemas['ResumenDeTrabajador'];

/** Un 4xx (período rechazado, 404) no se reintenta: se muestra el mensaje de la API. */
const sinReintentar4xx = (intentos: number, error: unknown) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1;

/** Los trabajadores (ADMIN y DUENO); `q` busca por DNI o nombre. */
export function useTrabajadores(q: string) {
  return useQuery({
    queryKey: claves.personal.trabajadores(q),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/trabajadores', { params: { query: { ...(q !== '' && { q }) } } })),
    retry: sinReintentar4xx,
  });
}

/** Las cuentas de acceso: solo ADMIN, por eso `habilitada` (el DUENO no las pide). */
export function useCuentas(habilitada: boolean) {
  return useQuery({
    queryKey: claves.personal.usuarios(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/usuarios', { params: { query: {} } })),
    enabled: habilitada,
    retry: sinReintentar4xx,
  });
}

/** Horas y calificación por trabajador en un período; la API rechaza un período al revés o de más de 93 días. */
export function useResumenDePersonal(desde: string, hasta: string, habilitada: boolean) {
  return useQuery({
    queryKey: claves.personal.resumen(desde, hasta),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/personal/resumen', { params: { query: { desde, hasta } } })),
    enabled: habilitada,
    retry: sinReintentar4xx,
  });
}

export type Anomalia = Esquemas['Anomalia'];

/** Anomalías del período (ADMIN): jornadas sin cierre, largas, descansos cortos… */
export function useAnomalias(desde: string, hasta: string, habilitada: boolean) {
  return useQuery({
    queryKey: claves.personal.anomalias(desde, hasta),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/personal/anomalias', { params: { query: { desde, hasta } } })),
    enabled: habilitada,
    retry: sinReintentar4xx,
  });
}

export type Jornada = Esquemas['JornadaResponse'];
export type Contrato = Esquemas['ContratoResponse'];
export type HistorialLaboral = Esquemas['HistorialLaboralResponse'];

/** Los contratos de un trabajador, del más reciente al más antiguo (ADMIN y DUENO). */
export function useContratos(trabajadorId: number) {
  return useQuery({
    queryKey: claves.personal.contratos(trabajadorId),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/trabajadores/{trabajadorId}/contratos', { params: { path: { trabajadorId } } })),
    retry: sinReintentar4xx,
  });
}

/** Desde su ingreso hasta el fin de su contrato vigente: días trabajados y faltados (ADMIN). */
export function useHistorialLaboral(trabajadorId: number) {
  return useQuery({
    queryKey: claves.personal.historialLaboral(trabajadorId),
    queryFn: async () =>
      exigir(await clienteApi().GET('/api/v1/personal/{trabajadorId}/historial-laboral', { params: { path: { trabajadorId } } })),
    retry: sinReintentar4xx,
  });
}

/** Las jornadas de un trabajador en un período (ADMIN). */
export function useJornadas(trabajadorId: number, desde: string, hasta: string, habilitada: boolean) {
  return useQuery({
    queryKey: claves.personal.jornadas(trabajadorId, desde, hasta),
    queryFn: async () =>
      exigir(
        await clienteApi().GET('/api/v1/personal/{trabajadorId}/jornadas', {
          params: { path: { trabajadorId }, query: { desde, hasta } },
        }),
      ),
    enabled: habilitada,
    retry: sinReintentar4xx,
  });
}

/** Un trabajador. Un 4xx (por ejemplo un 404) no se reintenta. */
export function useTrabajador(id: number) {
  return useQuery({
    queryKey: claves.personal.trabajador(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/trabajadores/{id}', { params: { path: { id } } })),
    retry: sinReintentar4xx,
  });
}

/** Una cuenta de acceso (ADMIN). */
export function useCuenta(id: number) {
  return useQuery({
    queryKey: claves.personal.usuario(id),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/usuarios/{id}', { params: { path: { id } } })),
    retry: sinReintentar4xx,
  });
}

export type DatosDeTrabajador = { nombres: string; apellidos: string; telefono?: string };
export type DatosDeCuenta = { rol: string; email?: string; trabajadorId?: number };

/**
 * Las escrituras de personal. Son funciones comunes (no `useMutation`): las contraseñas y los PIN que viajan
 * en el cuerpo no deben quedar guardados en la caché de mutaciones (frontend.md, seguridad). Tras guardar,
 * con éxito o error, se vuelven a pedir los datos de personal (otro administrador pudo cambiar lo mismo).
 */
export function useAccionesDePersonal() {
  const cliente = useQueryClient();
  // La programación también: vincular o dar de baja a alguien cambia las filas y nombres de la cuadrícula.
  const refrescar = () =>
    Promise.all([
      cliente.invalidateQueries({ queryKey: claves.personal.todo() }),
      cliente.invalidateQueries({ queryKey: claves.programacion.todo() }),
    ]);
  const conRefresco = async <T>(accion: () => Promise<T>): Promise<T> => {
    try {
      return await accion();
    } finally {
      void refrescar();
    }
  };
  return {
    registrarContrato: (trabajadorId: number, datos: { tipo: string; cargo: string; fechaInicio: string; fechaFin?: string; observacion?: string }) =>
      conRefresco(async () =>
        exigir(await clienteApi().POST('/api/v1/trabajadores/{trabajadorId}/contratos', { params: { path: { trabajadorId } }, body: datos }))),
    anularContrato: (trabajadorId: number, contratoId: number, motivo: string) =>
      conRefresco(async () =>
        exigir(
          await clienteApi().POST('/api/v1/trabajadores/{trabajadorId}/contratos/{contratoId}/anulacion', {
            params: { path: { trabajadorId, contratoId } },
            body: { motivo },
          }),
        )),
    terminarContrato: (trabajadorId: number, contratoId: number, datos: { fecha: string; motivo: string }) =>
      conRefresco(async () =>
        exigir(
          await clienteApi().POST('/api/v1/trabajadores/{trabajadorId}/contratos/{contratoId}/termino', {
            params: { path: { trabajadorId, contratoId } },
            body: datos,
          }),
        )),
    crearTrabajador: (datos: DatosDeTrabajador & { dni: string; fechaIngreso?: string }) =>
      conRefresco(async () => exigir(await clienteApi().POST('/api/v1/trabajadores', { body: datos }))),
    actualizarTrabajador: (id: number, datos: DatosDeTrabajador & { activo: boolean }) =>
      conRefresco(async () => exigir(await clienteApi().PUT('/api/v1/trabajadores/{id}', { params: { path: { id } }, body: datos }))),
    crearCuenta: (datos: DatosDeCuenta & { username: string; password: string }) =>
      conRefresco(async () => exigir(await clienteApi().POST('/api/v1/usuarios', { body: datos }))),
    actualizarCuenta: (id: number, datos: DatosDeCuenta & { activo: boolean }) =>
      conRefresco(async () => exigir(await clienteApi().PUT('/api/v1/usuarios/{id}', { params: { path: { id } }, body: datos }))),
    /** Corrige entrada y salida de una jornada con motivo; la API recalcula los minutos. */
    corregirJornada: (id: number, datos: { entrada: string; salida: string; motivo: string }) =>
      conRefresco(async () => exigir(await clienteApi().PUT('/api/v1/jornadas/{id}', { params: { path: { id } }, body: datos }))),
    restablecerClave: (id: number, password: string) =>
      conRefresco(async () => exigir(await clienteApi().POST('/api/v1/usuarios/{id}/clave', { params: { path: { id } }, body: { password } }))),
    asignarPin: (id: number, pin: string) =>
      conRefresco(async () => exigir(await clienteApi().POST('/api/v1/usuarios/{id}/pin', { params: { path: { id } }, body: { pin } }))),
  };
}
