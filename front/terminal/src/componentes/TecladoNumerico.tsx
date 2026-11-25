import { useEffect, useRef } from 'react';

type TecladoNumericoProps = {
  /** Con `false` las teclas se deshabilitan y el teclado físico se ignora. */
  activo: boolean;
  onDigito: (digito: string) => void;
  onBorrarUno: () => void;
  onBorrarTodo: () => void;
  /** Enter en el teclado físico (no en un botón ni en un campo de texto). */
  onConfirmar?: () => void;
};

const DIGITOS = ['1', '2', '3', '4', '5', '6', '7', '8', '9'] as const;

/** Si el foco está en un campo donde se escribe, el teclado físico es de ese campo. */
export function escribiendoEnUnCampo(destino: EventTarget | null): boolean {
  return destino instanceof HTMLElement && (destino.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(destino.tagName));
}

/**
 * Teclado numérico táctil (1–9, «C» = borrar todo, 0, «⌫» = borrar un dígito) con teclas de 44 px como mínimo.
 * También atiende el teclado físico: dígitos, Retroceso/Supr (uno), Escape (todo) y Enter (confirmar).
 */
export function TecladoNumerico({ activo, onDigito, onBorrarUno, onBorrarTodo, onConfirmar }: TecladoNumericoProps) {
  // Las acciones cambian en cada render: el oyente del documento lee siempre las últimas.
  const acciones = useRef({ onDigito, onBorrarUno, onBorrarTodo, onConfirmar });
  acciones.current = { onDigito, onBorrarUno, onBorrarTodo, onConfirmar };

  useEffect(() => {
    if (!activo) return;
    const alPulsar = (evento: KeyboardEvent) => {
      if (evento.ctrlKey || evento.metaKey || evento.altKey || escribiendoEnUnCampo(evento.target)) return;
      if (/^[0-9]$/.test(evento.key)) acciones.current.onDigito(evento.key);
      else if (evento.key === 'Backspace' || evento.key === 'Delete') acciones.current.onBorrarUno();
      else if (evento.key === 'Escape') acciones.current.onBorrarTodo();
      else if (evento.key === 'Enter' && !(evento.target instanceof HTMLButtonElement) && acciones.current.onConfirmar) {
        acciones.current.onConfirmar();
      } else return;
      evento.preventDefault();
    };
    document.addEventListener('keydown', alPulsar);
    return () => document.removeEventListener('keydown', alPulsar);
  }, [activo]);

  return (
    <div role="group" aria-label="Teclado del PIN" className="t-teclado">
      {DIGITOS.map((digito) => (
        <button key={digito} type="button" className="t-tecla" disabled={!activo} onClick={() => onDigito(digito)}>
          {digito}
        </button>
      ))}
      <button type="button" className="t-tecla t-tecla--accion" aria-label="Borrar todo" disabled={!activo} onClick={onBorrarTodo}>
        C
      </button>
      <button type="button" className="t-tecla" disabled={!activo} onClick={() => onDigito('0')}>
        0
      </button>
      <button type="button" className="t-tecla t-tecla--accion" aria-label="Borrar un dígito" disabled={!activo} onClick={onBorrarUno}>
        ⌫
      </button>
    </div>
  );
}
