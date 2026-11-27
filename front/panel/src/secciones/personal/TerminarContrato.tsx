import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import { useAccionesDePersonal } from '../../consultas/usePersonal';
import type { Contrato } from '../../consultas/usePersonal';

type Props = { trabajadorId: number; contrato: Contrato; onCancelar: () => void; onTerminado: () => void };

/** Terminar un contrato antes de su fin (renuncia, despido…). La API comprueba que la fecha caiga dentro del contrato. */
export function TerminarContrato({ trabajadorId, contrato, onCancelar, onTerminado }: Props) {
  const acciones = useAccionesDePersonal();
  const [fecha, setFecha] = useState('');
  const [motivo, setMotivo] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [pendiente, setPendiente] = useState(false);

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    if (fecha === '' || motivo.trim() === '') {
      setError('Indica el último día y el motivo.');
      return;
    }
    setPendiente(true);
    setError(undefined);
    try {
      await acciones.terminarContrato(trabajadorId, contrato.id ?? 0, { fecha, motivo: motivo.trim() });
      onTerminado();
    } catch (fallo) {
      setError(mensajeDeError(fallo, 'No se pudo terminar el contrato; inténtalo de nuevo'));
    } finally {
      setPendiente(false);
    }
  }

  return (
    <form className="personal-correccion" noValidate onSubmit={(e) => void enviar(e)}>
      <Campo etiqueta="Último día">
        <input type="date" name="fecha" required min={contrato.fechaInicio} {...(contrato.fechaFin != null && { max: contrato.fechaFin })} value={fecha} onChange={(e) => setFecha(e.target.value)} />
      </Campo>
      <Campo etiqueta="Motivo" ayuda="Queda en el historial de cambios.">
        <input name="motivo" autoComplete="off" maxLength={200} value={motivo} onChange={(e) => setMotivo(e.target.value)} />
      </Campo>
      {error !== undefined && (
        <p role="alert" className="g-campo__error">
          {error}
        </p>
      )}
      <div className="personal-botones">
        <Boton type="submit" variante="primario" disabled={pendiente}>
          Terminar
        </Boton>
        <Boton onClick={onCancelar}>Cancelar</Boton>
      </div>
    </form>
  );
}
