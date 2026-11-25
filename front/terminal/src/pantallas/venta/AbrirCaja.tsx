import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { FormEvent } from 'react';
import { normalizarMonto } from '../../consultas/decimal';
import { useAbrirCaja } from '../../consultas/useAbrirCaja';

type AbrirCajaProps = {
  /** Con la estación bloqueada no se abre caja. */
  bloqueada: boolean;
};

/** Sin caja abierta no se vende: el operador declara con cuánto efectivo empieza. */
export function AbrirCaja({ bloqueada }: AbrirCajaProps) {
  const abrir = useAbrirCaja();
  const [monto, setMonto] = useState('');
  const [errorLocal, setErrorLocal] = useState<string | undefined>();

  function alEnviar(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    if (bloqueada || abrir.isPending) return;
    const normalizado = normalizarMonto(monto);
    if (normalizado === null) {
      setErrorLocal('Escribe un monto con hasta 2 decimales (puede ser 0)');
      return;
    }
    setErrorLocal(undefined);
    abrir.mutate(normalizado);
  }

  // Un 409 (ya tenía una caja abierta) no es un error para el operador: el panel se vuelve a pedir y pasa a la venta.
  const errorDeEnvio =
    abrir.error === null || (abrir.error instanceof ErrorDeApi && abrir.error.estado === 409)
      ? undefined
      : abrir.error instanceof ErrorDeApi
        ? abrir.error.detalle
        : 'No se pudo conectar; inténtalo de nuevo';
  const error = errorLocal ?? errorDeEnvio;

  return (
    <form className="t-caja" onSubmit={alEnviar} aria-labelledby="abre-caja" noValidate>
      <h2 id="abre-caja" className="t-seccion__titulo">Abre tu caja</h2>
      <p className="t-caja__texto">Para vender necesitas una caja abierta. Cuenta tu efectivo inicial y escríbelo aquí.</p>
      <Campo etiqueta="Monto inicial (S/)" {...(error !== undefined && { error })}>
        <input
          name="montoInicial"
          type="text"
          inputMode="decimal"
          autoComplete="off"
          enterKeyHint="done"
          placeholder="0.00"
          value={monto}
          onChange={(evento) => setMonto(evento.target.value)}
        />
      </Campo>
      <Boton type="submit" variante="primario" className="t-boton-grande" disabled={bloqueada || abrir.isPending}>
        Abrir caja
      </Boton>
    </form>
  );
}
