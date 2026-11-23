import { ErrorDeApi, claves, exigir } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { clienteApi } from './cliente';

export type TipoDeReporte = 'diario' | 'semanal' | 'mensual';

type Opcional<T> = T | null | undefined;
export type VolumenDeReporte = { unidad?: Opcional<string>; cantidad?: Opcional<number> };

/**
 * El reporte tal como lo manda `GET /api/v1/reportes/*` (records de `reporte/dto/Reporte.java`). Se
 * declara a mano porque el documento OpenAPI fusiona los records de igual nombre simple (`Combustible`,
 * `Operador`, `Cajas`, `Tanque`, `Comprobantes`) con los de otras partes de la API y el tipo generado de
 * `Reporte` queda con formas que no son las del reporte. Montos y volúmenes llegan como números JSON.
 */
export type Reporte = {
  periodo: {
    tipo: string;
    clave: string;
    desde?: Opcional<string>;
    hasta?: Opcional<string>;
    estacionId?: Opcional<number>;
    estacionCodigo?: Opcional<string>;
  };
  ventas: {
    cantidad: number;
    anuladas: number;
    total?: Opcional<number>;
    gravada?: Opcional<number>;
    igv?: Opcional<number>;
    porMedioDePago?: Opcional<Record<string, number>>;
    porComprobante?: Opcional<Record<string, number>>;
  };
  comparacion?: Opcional<{
    periodoAnterior?: Opcional<string>;
    ventasAnterior?: Opcional<number>;
    totalAnterior?: Opcional<number>;
    galonesAnterior?: Opcional<number>;
    variacionTotal?: Opcional<number>;
    variacionGalones?: Opcional<number>;
  }>;
  combustible: {
    galones?: Opcional<number>;
    porProducto?: Opcional<
      Array<{ codigo?: Opcional<string>; nombre: string; galones?: Opcional<number>; importe?: Opcional<number>; unidad?: Opcional<string> }>
    >;
    porManguera?: Opcional<unknown[]>;
    volumenes?: Opcional<VolumenDeReporte[]>;
  };
  operadores?: Opcional<
    Array<{
      operador?: Opcional<string>;
      nombre: string;
      ventas: number;
      total?: Opcional<number>;
      galones?: Opcional<number>;
      terminales?: Opcional<string[]>;
      volumenes?: Opcional<VolumenDeReporte[]>;
    }>
  >;
  cajas: {
    cerradas: number;
    abiertas: number;
    diferenciaTotal?: Opcional<number>;
    cierres?: Opcional<
      Array<{
        cajaId?: Opcional<number>;
        operador?: Opcional<string>;
        fecha?: Opcional<string>;
        turno?: Opcional<string>;
        esperado?: Opcional<number>;
        contado?: Opcional<number>;
        diferencia?: Opcional<number>;
      }>
    >;
  };
  inventario?: Opcional<
    Array<{
      tanqueId?: Opcional<number>;
      tanque?: Opcional<string>;
      producto?: Opcional<string>;
      stockGal?: Opcional<number>;
      nivel?: Opcional<string>;
      mermaCalculada?: Opcional<boolean>;
      medidoGal?: Opcional<number>;
      mermaGal?: Opcional<number>;
      mermaPorcentaje?: Opcional<number>;
    }>
  >;
  comprobantes: {
    porEstado?: Opcional<Record<string, number>>;
    notasDeCredito?: Opcional<number>;
    totalAnulado?: Opcional<number>;
    rechazados?: Opcional<Array<{ numero?: Opcional<string>; tipo?: Opcional<string>; total?: Opcional<number>; mensaje?: Opcional<string> }>>;
  };
};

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
  return exigir(resultado) as unknown as Reporte;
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
