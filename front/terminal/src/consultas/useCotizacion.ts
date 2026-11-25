import { ErrorDeApi, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { useEffect, useMemo, useState } from 'react';
import { clienteApi } from './cliente';
import { comoDecimal } from './decimal';

export type Cotizacion = components['schemas']['Cotizacion'];
export type ItemCotizado = components['schemas']['ItemCotizado'];

/** Lo que se quiere cobrar: una manguera y un importe en soles (`S`) o un volumen (`V`), ya como texto decimal. */
export type ItemParaCotizar = { mangueraId: number; modo: 'S' | 'V'; entrada: string };

export type EstadoDeCotizacion =
  | { tipo: 'sin-item' }
  | { tipo: 'calculando' }
  | { tipo: 'lista'; cotizacion: Cotizacion; item: ItemCotizado }
  | { tipo: 'error'; mensaje: string };

/** Espera tras el último cambio antes de preguntar a la API (el operador sigue tecleando). */
export const ESPERA_DE_COTIZACION_MS = 300;

function useDemorado<T>(valor: T, ms: number): T {
  const [demorado, setDemorado] = useState(valor);
  useEffect(() => {
    const temporizador = setTimeout(() => setDemorado(valor), ms);
    return () => clearTimeout(temporizador);
  }, [valor, ms]);
  return demorado;
}

/**
 * Cuánto costaría la venta de un solo ítem: `POST /ventas/cotizacion`, 300 ms después del último cambio y
 * cancelando la petición anterior. El front no calcula nada: el total y el volumen equivalente salen de la API.
 * Siempre se vuelve a preguntar (el precio puede cambiar entre una pregunta y otra); `vigencia` va en la clave, así que
 * un precio nuevo deja de ofrecer la cotización anterior en ese mismo render.
 */
export function useCotizacion(item: ItemParaCotizar | null, vigencia = ''): EstadoDeCotizacion {
  const estable = useMemo(() => item, [item?.mangueraId, item?.modo, item?.entrada]);
  const demorado = useDemorado(estable, ESPERA_DE_COTIZACION_MS);
  const consulta = useQuery({
    // `vigencia` cambia cuando cambia el precio (aviso en vivo o panel nuevo): es otra pregunta y la anterior ya no vale.
    queryKey: ['terminal', 'cotizacion', demorado?.mangueraId, demorado?.modo, demorado?.entrada, vigencia],
    queryFn: async ({ signal }) => {
      const pedido = demorado!;
      const monto = pedido.modo === 'S' ? { importe: comoDecimal(pedido.entrada) } : { galones: comoDecimal(pedido.entrada) };
      return exigir(await clienteApi().POST('/api/v1/ventas/cotizacion', { body: { items: [{ mangueraId: pedido.mangueraId, ...monto }] }, signal }));
    },
    enabled: demorado !== null,
    staleTime: 0,
    gcTime: 0,
  });

  if (estable === null) return { tipo: 'sin-item' };
  // La respuesta es de lo último que se escribió, no de un valor anterior que aún está en espera.
  // Mientras se vuelve a preguntar (p. ej. tras un cambio de precio) no se ofrece el total anterior.
  if (demorado !== estable || consulta.isPending || consulta.isFetching) return { tipo: 'calculando' };
  if (consulta.isError) {
    return { tipo: 'error', mensaje: consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudo calcular el total; revisa la conexión' };
  }
  const primero = consulta.data.items?.[0];
  return primero === undefined ? { tipo: 'calculando' } : { tipo: 'lista', cotizacion: consulta.data, item: primero };
}
