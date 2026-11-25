import { useEffect, useRef } from 'react';
import { escribiendoEnUnCampo } from '../../componentes/TecladoNumerico';
import type { Tecla } from './entrada';

type TecladoDeMontoProps = {
  /** Con `false` las teclas se deshabilitan y el teclado físico se ignora. */
  activo: boolean;
  onTecla: (tecla: Tecla) => void;
  /** Enter en el teclado físico (no en un botón ni en un campo de texto). */
  onConfirmar?: () => void;
};

const TECLAS: ReadonlyArray<{ tecla: Tecla; texto: string; nombre: string }> = [
  ...(['1', '2', '3', '4', '5', '6', '7', '8', '9'] as const).map((d) => ({ tecla: d, texto: d, nombre: d })),
  { tecla: '.', texto: '.', nombre: 'Punto decimal' },
  { tecla: '0', texto: '0', nombre: '0' },
  { tecla: 'borrar', texto: '⌫', nombre: 'Borrar' },
];

/**
 * Teclado de monto (prototipo Main): 1–9, «.», 0 y «⌫», teclas de 48 px. Entrega la tecla; las reglas de lo que se
 * puede escribir están en `entrada.ts`. También atiende el teclado físico: dígitos, punto o coma, Retroceso y Enter.
 */
export function TecladoDeMonto({ activo, onTecla, onConfirmar }: TecladoDeMontoProps) {
  // Las acciones cambian en cada render: el oyente del documento lee siempre las últimas.
  const acciones = useRef({ onTecla, onConfirmar });
  acciones.current = { onTecla, onConfirmar };

  useEffect(() => {
    if (!activo) return;
    const alPulsar = (evento: KeyboardEvent) => {
      if (evento.ctrlKey || evento.metaKey || evento.altKey || escribiendoEnUnCampo(evento.target)) return;
      if (/^[0-9]$/.test(evento.key)) acciones.current.onTecla(evento.key as Tecla);
      else if (evento.key === '.' || evento.key === ',') acciones.current.onTecla('.');
      else if (evento.key === 'Backspace' || evento.key === 'Delete') acciones.current.onTecla('borrar');
      else if (evento.key === 'Enter' && !(evento.target instanceof HTMLButtonElement) && acciones.current.onConfirmar) {
        acciones.current.onConfirmar();
      } else return;
      evento.preventDefault();
    };
    document.addEventListener('keydown', alPulsar);
    return () => document.removeEventListener('keydown', alPulsar);
  }, [activo]);

  return (
    <div role="group" aria-label="Teclado numérico" className="t-teclado-monto">
      {TECLAS.map(({ tecla, texto, nombre }) => (
        <button key={tecla} type="button" className="t-tecla-monto" aria-label={nombre} disabled={!activo} onClick={() => onTecla(tecla)}>
          {texto}
        </button>
      ))}
    </div>
  );
}
