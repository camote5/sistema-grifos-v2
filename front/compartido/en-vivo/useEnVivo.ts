import { useQueryClient } from '@tanstack/react-query';
import type { QueryKey } from '@tanstack/react-query';
import { use, useEffect, useRef } from 'react';
import { ContextoEnVivo } from './EnVivoProvider';
import { EVENTOS } from './conexion';
import type { EstadoDeConexion, EventoEnVivo } from './conexion';

function usarContexto() {
  const valor = use(ContextoEnVivo);
  if (!valor) throw new Error('useEnVivo debe usarse dentro de <EnVivoProvider>');
  return valor;
}

export function useEstadoDeConexion(): EstadoDeConexion {
  return usarContexto().estado;
}

/** Intervalo de consulta de respaldo: solo mientras no hay conexión en vivo. */
export function useIntervaloDeRespaldo(): number | false {
  return useEstadoDeConexion() === 'respaldo' ? 30_000 : false;
}

/**
 * Con cada evento invalida las claves del mapa y deja que TanStack Query vuelva a consultar.
 * Nunca usa los datos del evento (llegan sin orden garantizado). Con `cadaMs`, invalida como
 * máximo una vez por ventana por tipo de evento: el primero de inmediato, el resto se funde en uno al cierre.
 */
export function useEnVivo(
  mapa: Partial<Record<EventoEnVivo, QueryKey[]>>,
  opciones: { cadaMs?: number } = {},
): void {
  const { conexion } = usarContexto();
  const cliente = useQueryClient();
  const mapaActual = useRef(mapa);
  mapaActual.current = mapa;
  const cadaMs = opciones.cadaMs ?? 0;

  useEffect(() => {
    const ultima = new Map<EventoEnVivo, number>();
    const pendientes = new Map<EventoEnVivo, ReturnType<typeof setTimeout>>();

    const invalidar = (evento: EventoEnVivo) => {
      ultima.set(evento, Date.now());
      for (const queryKey of mapaActual.current[evento] ?? []) {
        void cliente.invalidateQueries({ queryKey });
      }
    };

    const quitar = EVENTOS.map((evento) =>
      conexion.alRecibir(evento, () => {
        if (!mapaActual.current[evento] || pendientes.has(evento)) return;
        const falta = (ultima.get(evento) ?? -Infinity) + cadaMs - Date.now();
        if (falta <= 0) {
          invalidar(evento);
          return;
        }
        pendientes.set(
          evento,
          setTimeout(() => {
            pendientes.delete(evento);
            invalidar(evento);
          }, falta),
        );
      }),
    );

    return () => {
      quitar.forEach((q) => q());
      pendientes.forEach(clearTimeout);
    };
  }, [conexion, cliente, cadaMs]);
}
