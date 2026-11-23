import { useQueryClient } from '@tanstack/react-query';
import type { QueryKey } from '@tanstack/react-query';
import { use, useCallback, useEffect, useRef } from 'react';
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
 * máximo una vez por ventana POR CLAVE (no por tipo de evento): el primero de inmediato, el resto se
 * funde en uno al cierre. Así varios tipos de evento que apuntan a la misma consulta no la repiten.
 * Al volver a `en-vivo` desde `respaldo` o `conectando` invalida cada clave una vez (durante la
 * caída se perdieron eventos) y esa invalidación también abre la ventana de la clave.
 */
export function useEnVivo(
  mapa: Partial<Record<EventoEnVivo, QueryKey[]>>,
  opciones: { cadaMs?: number } = {},
): void {
  const { conexion, estado } = usarContexto();
  const cliente = useQueryClient();
  const mapaActual = useRef(mapa);
  mapaActual.current = mapa;
  const cadaMs = opciones.cadaMs ?? 0;
  // La ventana se lleva por clave serializada y la comparten los eventos y la puesta al día:
  // dos tipos de evento con la misma clave, o un evento justo tras reconectar, no repiten la consulta.
  const ultima = useRef(new Map<string, number>());
  const pendientes = useRef(new Map<string, ReturnType<typeof setTimeout>>());

  // Único camino que invalida: deja la marca de la ventana y descarta el aviso final que ya no hace falta.
  const invalidar = useCallback(
    (queryKey: QueryKey, id: string) => {
      const pendiente = pendientes.current.get(id);
      if (pendiente !== undefined) {
        clearTimeout(pendiente);
        pendientes.current.delete(id);
      }
      ultima.current.set(id, Date.now());
      void cliente.invalidateQueries({ queryKey });
    },
    [cliente],
  );

  useEffect(() => {
    const alEvento = (queryKey: QueryKey) => {
      const id = JSON.stringify(queryKey);
      if (pendientes.current.has(id)) return;
      const falta = (ultima.current.get(id) ?? -Infinity) + cadaMs - Date.now();
      if (falta <= 0) {
        invalidar(queryKey, id);
        return;
      }
      pendientes.current.set(
        id,
        setTimeout(() => invalidar(queryKey, id), falta),
      );
    };

    const quitar = EVENTOS.map((evento) =>
      conexion.alRecibir(evento, () => {
        for (const queryKey of mapaActual.current[evento] ?? []) alEvento(queryKey);
      }),
    );
    const temporizadores = pendientes.current;

    return () => {
      quitar.forEach((q) => q());
      temporizadores.forEach(clearTimeout);
      temporizadores.clear();
    };
  }, [conexion, cadaMs, invalidar]);

  // Puesta al día tras una caída: se compara con el estado anterior.
  const anterior = useRef(estado);
  useEffect(() => {
    const venia = anterior.current;
    anterior.current = estado;
    if (estado !== 'en-vivo' || venia === 'en-vivo') return;
    const vistas = new Set<string>();
    for (const claves of Object.values(mapaActual.current)) {
      for (const queryKey of claves) {
        const id = JSON.stringify(queryKey);
        if (vistas.has(id)) continue;
        vistas.add(id);
        invalidar(queryKey, id);
      }
    }
  }, [estado, invalidar]);
}

/**
 * Llama a `fn` con cada evento de la lista, sin pasarle datos del evento y sin invalidar nada.
 * Para avisos que el usuario decide aplicar (p. ej. «3 nuevos · mostrar»), a diferencia de `useEnVivo`.
 * Siempre se llama a la última `fn`; no hace falta envolverla en `useCallback`.
 */
export function useAlRecibir(eventos: EventoEnVivo[], fn: () => void): void {
  const { conexion } = usarContexto();
  const fnActual = useRef(fn);
  fnActual.current = fn;
  // La lista llega nueva en cada render: se compara por contenido para no re-suscribir sin motivo.
  const claveDeEventos = eventos.join(',');
  useEffect(() => {
    const quitar = (claveDeEventos === '' ? [] : (claveDeEventos.split(',') as EventoEnVivo[])).map((evento) =>
      conexion.alRecibir(evento, () => fnActual.current()),
    );
    return () => quitar.forEach((q) => q());
  }, [conexion, claveDeEventos]);
}
