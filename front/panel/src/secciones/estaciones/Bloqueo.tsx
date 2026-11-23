import { Boton, Campo, Dialogo } from '@grifo/compartido/ui';
import { useEffect, useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError, operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { DialogoDeConfirmacion } from '../../componentes/DialogoDeConfirmacion';
import { useAccionesDeEstaciones } from '../../consultas/useEstaciones';
import type { EstacionDeLista } from '../../consultas/useEstaciones';

type BloqueoProps = {
  estacion: EstacionDeLista;
  /** El resultado (éxito o el motivo de la API) lo anuncia la página: sigue visible cuando la tarjeta cambia. */
  onAviso: (aviso: Aviso) => void;
};

type Intencion = 'bloquear' | 'desbloquear';

/**
 * Bloqueo remoto de emergencia (ADMIN y DUEÑO). Bloquear pide el motivo y dice qué pasa; desbloquear pide
 * confirmación. La acción se fija al abrir el diálogo: si otra persona cambia el estado mientras tanto, el
 * diálogo se cierra y lo dice, en vez de convertirse en la acción contraria. Con éxito o error la lista y el
 * monitoreo se vuelven a pedir (`useAccionesDeEstaciones`).
 */
export function Bloqueo({ estacion, onAviso }: BloqueoProps) {
  const { bloquear } = useAccionesDeEstaciones();
  const [intencion, setIntencion] = useState<Intencion | undefined>();
  const [motivo, setMotivo] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [rechazo, setRechazo] = useState<string | undefined>();
  const nombre = estacion.nombre ?? '';
  const id = estacion.id ?? 0;
  const bloqueada = estacion.bloqueada === true;
  // La estación ya está como la persona quería dejarla: otra persona se le adelantó.
  const seAdelantaron = intencion !== undefined && (intencion === 'bloquear') === bloqueada;

  const cerrar = () => {
    setIntencion(undefined);
    setMotivo('');
    setError(undefined);
    setRechazo(undefined);
  };

  useEffect(() => {
    if (!seAdelantaron) return;
    onAviso({ tipo: 'error', texto: `Otra persona ya ${intencion === 'bloquear' ? 'bloqueó' : 'desbloqueó'} ${nombre}; no se hizo nada.` });
    setIntencion(undefined);
    setMotivo('');
    setError(undefined);
    setRechazo(undefined);
    // Solo cuando se detecta el adelanto: el aviso no depende de nada más.
  }, [seAdelantaron]);

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (bloquear.isPending) return;
    const texto = motivo.trim();
    if (texto === '') {
      setError('Escribe el motivo del bloqueo.');
      return;
    }
    setRechazo(undefined);
    try {
      await bloquear.mutateAsync({ id, bloquear: true, motivo: texto });
    } catch (fallo) {
      // Se queda abierto con el motivo escrito: se corrige y se reintenta sin volver a escribir.
      setRechazo(mensajeDeError(fallo, 'No se pudo bloquear la estación; inténtalo de nuevo'));
      return;
    }
    onAviso({ tipo: 'ok', texto: `${nombre}: bloqueada, no se puede vender.` });
    cerrar();
  }

  return (
    <>
      {bloqueada ? (
        <Boton variante="primario" aria-label={`Desbloquear ${nombre}`} onClick={() => setIntencion('desbloquear')}>
          Desbloquear
        </Boton>
      ) : (
        <Boton variante="peligro" aria-label={`Bloqueo de emergencia de ${nombre}`} onClick={() => setIntencion('bloquear')}>
          Bloqueo de emergencia
        </Boton>
      )}
      <DialogoDeConfirmacion
        abierto={intencion === 'desbloquear' && !seAdelantaron}
        titulo="Desbloquear estación"
        confirmar="Sí, desbloquear"
        onCerrar={cerrar}
        onConfirmar={() =>
          operar(() => bloquear.mutateAsync({ id, bloquear: false }), `${nombre}: desbloqueada, ya se puede vender.`, onAviso)
        }
      >
        <p>¿Desbloquear {nombre}? Ya se podrá vender y abrir cajas.</p>
      </DialogoDeConfirmacion>
      <Dialogo abierto={intencion === 'bloquear' && !seAdelantaron} titulo="Bloqueo de emergencia" onCerrar={cerrar}>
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
          {rechazo !== undefined && (
            <p role="alert" className="g-campo__error">
              {rechazo}
            </p>
          )}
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
