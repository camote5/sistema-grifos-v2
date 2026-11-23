import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type TipoDeReporte = 'diario' | 'semanal' | 'mensual';

type Esquemas = components['schemas'];
type Secciones = 'periodo' | 'ventas' | 'combustible' | 'cajas' | 'comprobantes';
/** El reporte del documento OpenAPI; las secciones que la API siempre manda se tipan como presentes. */
export type Reporte = Required<Pick<Esquemas['Reporte'], Secciones>> & Omit<Esquemas['Reporte'], Secciones>;
export type VolumenDeReporte = Esquemas['Volumen'];

async function pedir(tipo: TipoDeReporte, clave: string | undefined, estacionId: number | undefined) {
  const estacion = estacionId === undefined ? {} : { estacionId };
  const cliente = clienteApi();
  // Sin clave la API responde con el período actual.
  const resultado =
    tipo === 'diario'
      ? await cliente.GET('/api/v1/reportes/diario', { params: { query: { ...(clave && { fecha: clave }), ...estacion } } })
      : tipo === 'semanal'
        ? await cliente.GET('/api/v1/reportes/semanal', { params: { query: { ...(clave && { semana: clave }), ...estacion } } })
        : await cliente.GET('/api/v1/reportes/mensual', { params: { query: { ...(clave && { mes: clave }), ...estacion } } });
  return exigir(resultado) as Reporte;
}

/**
 * Reporte de un período. `clave` vacía es el período actual; `estacionId` vacío son todas las estaciones.
 * Un 4xx (clave inválida) no se reintenta: se muestra el mensaje de la API.
 */
export function useReporte(tipo: TipoDeReporte, clave: string | undefined, estacionId: number | undefined, habilitada: boolean) {
  return useQuery({
    queryKey: claves.reportes.uno(tipo, clave, estacionId),
    queryFn: () => pedir(tipo, clave, estacionId),
    enabled: habilitada,
    retry: (intentos, error) => !(error instanceof ErrorDeApi && error.estado < 500) && intentos < 1,
  });
}
