import { Boton, Dialogo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { ReactNode } from 'react';

type DialogoDeConfirmacionProps = {
  abierto: boolean;
  titulo: string;
  /** Texto del botón que confirma: «Sí, desvincular». */
  confirmar: string;
  variante?: 'primario' | 'peligro';
  onCerrar: () => void;
  /**
   * Hace la acción. No debe rechazar: el resultado (éxito o el motivo de la API) lo deja la página en su
   * zona de avisos con `operar`, así sigue visible cuando el diálogo se cierra y la lista cambia.
   */
  onConfirmar: () => Promise<void>;
  /** La consecuencia, en palabras de quien lo hace. */
  children: ReactNode;
};

/** Confirmación de una acción con efecto inmediato en la playa: dice qué pasa, y «Cancelar» sale sin hacer nada. */
export function DialogoDeConfirmacion({
  abierto,
  titulo,
  confirmar,
  variante = 'primario',
  onCerrar,
  onConfirmar,
  children,
}: DialogoDeConfirmacionProps) {
  const [pendiente, setPendiente] = useState(false);

  async function aceptar() {
    if (pendiente) return;
    setPendiente(true);
    try {
      await onConfirmar();
    } finally {
      setPendiente(false);
      onCerrar();
    }
  }

  return (
    <Dialogo abierto={abierto} titulo={titulo} onCerrar={onCerrar}>
      <div className="panel-eliminar">
        {children}
        <div className="panel-eliminar__botones">
          <Boton onClick={onCerrar}>Cancelar</Boton>
          <Boton variante={variante} disabled={pendiente} onClick={() => void aceptar()}>
            {confirmar}
          </Boton>
        </div>
      </div>
    </Dialogo>
  );
}
