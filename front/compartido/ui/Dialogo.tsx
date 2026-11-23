import { useEffect, useId, useRef } from 'react';
import type { ReactNode } from 'react';
import { Boton } from './Boton';

type DialogoProps = {
  abierto: boolean;
  titulo: string;
  onCerrar: () => void;
  children: ReactNode;
};

/**
 * Modal nativo: `<dialog>` abierto con `showModal()`. El navegador da página inerte, foco contenido,
 * capa superior y Escape; no se agrega role, aria-modal ni trampa de foco. El padre manda con `abierto`.
 */
export function Dialogo({ abierto, titulo, onCerrar, children }: DialogoProps) {
  const ref = useRef<HTMLDialogElement>(null);
  const idTitulo = useId();

  useEffect(() => {
    const dialogo = ref.current;
    if (dialogo === null) return;
    if (abierto && !dialogo.open) {
      dialogo.showModal();
    } else if (!abierto && dialogo.open) {
      dialogo.close();
    }
  }, [abierto]);

  return (
    <dialog
      ref={ref}
      className="g-dialogo"
      aria-labelledby={idTitulo}
      // Escape: se pide cerrar al padre y es él quien cierra al bajar `abierto`.
      onCancel={(evento) => {
        evento.preventDefault();
        onCerrar();
      }}
      // Respaldo: si el navegador cierra sin pasar por `cancel` (Escape repetido), se avisa igual.
      onClose={() => {
        if (abierto) onCerrar();
      }}
    >
      <header className="g-dialogo__cabecera">
        <h2 id={idTitulo}>{titulo}</h2>
        <Boton variante="secundario" onClick={onCerrar}>
          Cerrar
        </Boton>
      </header>
      <div className="g-dialogo__cuerpo">{children}</div>
    </dialog>
  );
}
