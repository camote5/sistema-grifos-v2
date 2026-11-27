import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import { useAccionesDePersonal } from '../../consultas/usePersonal';
import type { Contrato } from '../../consultas/usePersonal';

type Props = { trabajadorId: number; contrato: Contrato; onCancelar: () => void; onAnulado: () => void };

/** Anular un contrato mal registrado: deja de contar (cruces, antigüedad, historial) pero no se borra. */
export function AnularContrato({ trabajadorId, contrato, onCancelar, onAnulado }: Props) {
  const acciones = useAccionesDePersonal();
  const [motivo, setMotivo] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [pendiente, setPendiente] = useState(false);

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    if (motivo.trim() === '') {
      setError('Indica por qué se anula.');
      return;
    }
    setPendiente(true);
    setError(undefined);
    try {
      await acciones.anularContrato(trabajadorId, contrato.id ?? 0, motivo.trim());
      onAnulado();
    } catch (fallo) {
      setError(mensajeDeError(fallo, 'No se pudo anular el contrato; inténtalo de nuevo'));
    } finally {
      setPendiente(false);
    }
  }

  return (
    <form className="personal-correccion" noValidate onSubmit={(e) => void enviar(e)}>
      <p className="personal-ayuda">Úsalo solo para un contrato registrado por error: deja de contar, pero queda en el historial.</p>
      <Campo etiqueta="Motivo">
        <input name="motivo" autoComplete="off" maxLength={200} value={motivo} onChange={(e) => setMotivo(e.target.value)} />
      </Campo>
      {error !== undefined && (
        <p role="alert" className="g-campo__error">
          {error}
        </p>
      )}
      <div className="personal-botones">
        <Boton type="submit" variante="primario" disabled={pendiente}>
          Anular
        </Boton>
        <Boton onClick={onCancelar}>Cancelar</Boton>
      </div>
    </form>
  );
}
