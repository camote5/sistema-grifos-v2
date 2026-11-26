import { formatoSoles } from '@grifo/compartido/ui';
import { useEffect, useRef, useState } from 'react';
import type { Combustible } from './usePanelDeTerminal';

/** Cuánto se queda a la vista el aviso de un precio nuevo. */
export const AVISO_DE_PRECIO_MS = 15_000;

/**
 * Compara los precios del panel con los de la vez anterior y devuelve «Nuevo precio de {producto}: S/ {precio}» (uno
 * por combustible cambiado). El aviso en vivo no trae el precio (sus datos no se usan): sale del panel que se vuelve a
 * pedir. La primera carga no avisa nada.
 */
export function useAvisoDePrecio(combustibles: Combustible[] | undefined): string {
  const anteriores = useRef<Map<number, number | undefined> | null>(null);
  const [aviso, setAviso] = useState('');

  useEffect(() => {
    if (combustibles === undefined) return;
    const actuales = new Map(combustibles.map((c) => [c.productoId ?? 0, c.precio] as const));
    const previos = anteriores.current;
    anteriores.current = actuales;
    if (previos === null) return;
    const cambiados = combustibles.filter((c) => previos.has(c.productoId ?? 0) && previos.get(c.productoId ?? 0) !== c.precio);
    if (cambiados.length === 0) return;
    setAviso(cambiados.map((c) => `Nuevo precio de ${c.nombreCorto ?? c.nombre}: ${formatoSoles(String(c.precio ?? 0))}`).join(' · '));
  }, [combustibles]);

  // El temporizador es del texto del aviso, no de la comparación: otro cambio del panel no lo cancela.
  useEffect(() => {
    if (aviso === '') return;
    const temporizador = setTimeout(() => setAviso(''), AVISO_DE_PRECIO_MS);
    return () => clearTimeout(temporizador);
  }, [aviso]);

  return aviso;
}
