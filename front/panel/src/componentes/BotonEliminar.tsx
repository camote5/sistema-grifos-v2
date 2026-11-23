import { Boton, Dialogo } from '@grifo/compartido/ui';
import { useState } from 'react';
import { mensajeDeError } from './Aviso';

type BotonEliminarProps = {
  /** Lo que lleva el título del diálogo: «Eliminar I-01». */
  codigo: string;
  /** Cómo se nombra en la pregunta: «la isla I-01». */
  que: string;
  /** Hace el DELETE. Si la API lo rechaza (movimientos, fuera de plazo) su motivo se ve en el diálogo y nada se borra. */
  eliminar: () => Promise<unknown>;
  deshabilitado?: boolean;
};

/** «Eliminar» siempre pide confirmación: un `Dialogo` con las consecuencias y, si la API rechaza, su `detalle`. */
export function BotonEliminar({ codigo, que, eliminar, deshabilitado = false }: BotonEliminarProps) {
  const [abierto, setAbierto] = useState(false);
  const [pendiente, setPendiente] = useState(false);
  const [error, setError] = useState<string | undefined>();

  const cerrar = () => {
    setAbierto(false);
    setError(undefined);
  };

  async function confirmar() {
    if (pendiente) return;
    setPendiente(true);
    setError(undefined);
    try {
      await eliminar();
      setAbierto(false);
    } catch (fallo) {
      setError(mensajeDeError(fallo, 'No se pudo eliminar; inténtalo de nuevo'));
    } finally {
      setPendiente(false);
    }
  }

  return (
    <>
      <Boton variante="peligro" disabled={deshabilitado} aria-label={`Eliminar ${codigo}`} onClick={() => setAbierto(true)}>
        Eliminar
      </Boton>
      <Dialogo abierto={abierto} titulo={`Eliminar ${codigo}`} onCerrar={cerrar}>
        <div className="panel-eliminar">
          <p>¿Eliminar {que}? Queda en el historial de cambios y no se puede deshacer.</p>
          {error !== undefined && (
            <p role="alert" className="g-campo__error">
              {error}
            </p>
          )}
          <div className="panel-eliminar__botones">
            <Boton onClick={cerrar}>Cancelar</Boton>
            <Boton variante="peligro" disabled={pendiente} onClick={() => void confirmar()}>
              Sí, eliminar
            </Boton>
          </div>
        </div>
      </Dialogo>
    </>
  );
}
