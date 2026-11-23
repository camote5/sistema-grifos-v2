import { Boton, Campo, Dialogo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { DialogoDeConfirmacion } from '../../componentes/DialogoDeConfirmacion';
import { useAccionesDeEstaciones } from '../../consultas/useEstaciones';
import type { EstacionDeLista } from '../../consultas/useEstaciones';

type BloqueoProps = {
  estacion: EstacionDeLista;
  /** El resultado (éxito o el motivo de la API) lo anuncia la página: sigue visible cuando la tarjeta cambia. */
  onAviso: (aviso: Aviso) => void;
};

/**
 * Bloqueo remoto de emergencia (ADMIN y DUEÑO). Bloquear pide el motivo y dice qué pasa; desbloquear pide
 * confirmación. Con éxito o error la lista y el monitoreo se vuelven a pedir (`useAccionesDeEstaciones`).
 */
export function Bloqueo({ estacion, onAviso }: BloqueoProps) {
  const { bloquear } = useAccionesDeEstaciones();
  const [abierto, setAbierto] = useState(false);
  const [motivo, setMotivo] = useState('');
  const [error, setError] = useState<string | undefined>();
  const nombre = estacion.nombre ?? '';
  const id = estacion.id ?? 0;

  const cerrar = () => {
    setAbierto(false);
    setMotivo('');
    setError(undefined);
  };

  if (estacion.bloqueada) {
    return (
      <>
        <Boton variante="primario" aria-label={`Desbloquear ${nombre}`} onClick={() => setAbierto(true)}>
          Desbloquear
        </Boton>
        <DialogoDeConfirmacion
          abierto={abierto}
          titulo="Desbloquear estación"
          confirmar="Sí, desbloquear"
          onCerrar={cerrar}
          onConfirmar={() =>
            operar(
              () => bloquear.mutateAsync({ id, bloquear: false }),
              `${nombre}: desbloqueada, ya se puede vender.`,
              onAviso,
            )
          }
        >
          <p>¿Desbloquear {nombre}? Ya se podrá vender y abrir cajas.</p>
        </DialogoDeConfirmacion>
      </>
    );
  }

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (bloquear.isPending) return;
    const texto = motivo.trim();
    if (texto === '') {
      setError('Escribe el motivo del bloqueo.');
      return;
    }
    await operar(
      () => bloquear.mutateAsync({ id, bloquear: true, motivo: texto }),
      `${nombre}: bloqueada, no se puede vender.`,
      onAviso,
    );
    cerrar();
  }

  return (
    <>
      <Boton variante="peligro" aria-label={`Bloqueo de emergencia de ${nombre}`} onClick={() => setAbierto(true)}>
        Bloqueo de emergencia
      </Boton>
      <Dialogo abierto={abierto} titulo="Bloqueo de emergencia" onCerrar={cerrar}>
        <form className="panel-eliminar" noValidate onSubmit={(e) => void enviar(e)}>
          <p>Mientras dure, la estación no vende ni abre cajas.</p>
          <Campo etiqueta="Motivo" {...(error !== undefined && { error })}>
            <input
              name="motivo"
              maxLength={200}
              autoComplete="off"
              placeholder="Fuga, corte de luz, inspección…"
              value={motivo}
              onChange={(e) => {
                setMotivo(e.target.value);
                setError(undefined);
              }}
            />
          </Campo>
          <div className="panel-eliminar__botones">
            <Boton onClick={cerrar}>Cancelar</Boton>
            <Boton type="submit" variante="peligro" disabled={bloquear.isPending}>
              Bloquear estación
            </Boton>
          </div>
        </form>
      </Dialogo>
    </>
  );
}
