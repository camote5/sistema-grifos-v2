import { claves, exigir } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { useQuery } from '@tanstack/react-query';
import { useSearchParams } from 'react-router';
import { clienteApi } from './cliente';

export type Estacion = components['schemas']['EstacionResponse'];

const SIN_ESTACIONES: Estacion[] = [];

/**
 * La estación con la que trabajan Resumen, Comprobantes, Cajas y Reportes. Vive en `?estacion=` de la URL
 * (reemplaza al `elegir_estacion` de Django, que la guardaba en la sesión); sin ella, o con un id que no
 * existe, es la primera. `listo` es falso hasta que llega la lista: las secciones esperan para no pedir
 * sus datos dos veces (sin estación y luego con ella).
 */
export function useEstacionElegida() {
  const consulta = useQuery({
    queryKey: claves.estaciones.lista(),
    queryFn: async () => exigir(await clienteApi().GET('/api/v1/estaciones', { params: { query: { soloActivas: true } } })),
    staleTime: 5 * 60_000,
  });
  const [parametros, fijarParametros] = useSearchParams();
  const estaciones = consulta.data ?? SIN_ESTACIONES;
  const elegida = estaciones.find((e) => String(e.id) === parametros.get('estacion')) ?? estaciones[0];

  function elegir(id: number) {
    fijarParametros((previos) => {
      const siguientes = new URLSearchParams(previos);
      siguientes.set('estacion', String(id));
      return siguientes;
    });
  }

  return {
    estaciones,
    elegida,
    estacionId: elegida?.id,
    elegir,
    listo: !consulta.isPending,
    /** La lista no llegó: las secciones piden todas las estaciones hasta que se reintente. */
    falla: consulta.isError,
    reintentar: () => void consulta.refetch(),
  };
}
