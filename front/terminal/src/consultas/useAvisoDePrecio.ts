import { formatoSoles } from '@grifo/compartido/ui';
import { useCallback, useEffect, useRef, useState } from 'react';
import type { Combustible } from './usePanelDeTerminal';

/**
 * Compara los precios del panel con los de la vez anterior y devuelve «Nuevo precio de {producto}: S/ {precio}» (uno
 * por combustible cambiado). El aviso en vivo no trae el precio (sus datos no se usan): sale del panel que se vuelve a
 * pedir. La primera carga no avisa nada.
 *
 * El aviso se queda hasta que el operador lo cierra: pudo llegar mientras atendía a un cliente. Si un combustible
 * vuelve a cambiar antes de cerrarlo, se ve su último precio.
 */
export function useAvisoDePrecio(combustibles: Combustible[] | undefined): { aviso: string; cerrar: () => void } {
  const anteriores = useRef<Map<number, number | undefined> | null>(null);
  const [cambios, setCambios] = useState<ReadonlyMap<number, string>>(new Map());

  useEffect(() => {
    if (combustibles === undefined) return;
    const actuales = new Map(combustibles.map((c) => [c.productoId ?? 0, c.precio] as const));
    const previos = anteriores.current;
    anteriores.current = actuales;
    if (previos === null) return;
    const cambiados = combustibles.filter((c) => previos.has(c.productoId ?? 0) && previos.get(c.productoId ?? 0) !== c.precio);
    if (cambiados.length === 0) return;
    setCambios((vistos) => {
      const siguientes = new Map(vistos);
      for (const c of cambiados) {
        siguientes.set(c.productoId ?? 0, `Nuevo precio de ${c.nombreCorto ?? c.nombre}: ${formatoSoles(String(c.precio ?? 0))}`);
      }
      return siguientes;
    });
  }, [combustibles]);

  const cerrar = useCallback(() => setCambios(new Map()), []);
  return { aviso: [...cambios.values()].join(' · '), cerrar };
}
