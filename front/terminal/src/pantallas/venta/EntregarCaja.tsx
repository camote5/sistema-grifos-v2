import { ErrorDeApi } from '@grifo/compartido/api';
import type { components } from '@grifo/compartido/api';
import { Boton, Campo, Dialogo, formatoSoles } from '@grifo/compartido/ui';
import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { normalizarMonto } from '../../consultas/decimal';
import { useEntregarCaja } from '../../consultas/useEntregarCaja';

type EntregarCajaProps = {
  abierto: boolean;
  onCerrar: () => void;
  caja: components['schemas']['CajaResponse'];
  /** La caja quedó entregada: el efectivo declarado (ya normalizado) para el aviso de la pantalla. */
  onEntregada: (entrega: { cajaId: number; efectivoDeclarado: string }) => void;
};

/**
 * «Entregar caja» (backend 4.6): el operador cuenta su efectivo y lo declara; muestra el efectivo esperado que da la
 * API y no calcula ninguna diferencia (la calcula el administrador al cerrar la caja).
 */
export function EntregarCaja({ abierto, onCerrar, caja, onEntregada }: EntregarCajaProps) {
  const entrega = useEntregarCaja();
  const campo = useRef<HTMLInputElement>(null);
  // `Dialogo` abre con showModal() (enfoca «Cerrar»): el foco va al campo del efectivo, ya con el diálogo abierto.
  useEffect(() => {
    if (abierto) campo.current?.focus();
  }, [abierto]);
  const [efectivo, setEfectivo] = useState('');
  const [observacion, setObservacion] = useState('');
  const [errorLocal, setErrorLocal] = useState<string | undefined>();

  const esperado = caja.resumen?.efectivoEsperado ?? caja.efectivoEsperado ?? 0;
  const errorDeEnvio =
    entrega.error === null
      ? undefined
      : entrega.error instanceof ErrorDeApi && entrega.error.estado < 500
        ? entrega.error.detalle
        : 'No se pudo entregar la caja; revisa la conexión y reintenta';
  const error = errorLocal ?? errorDeEnvio;

  function alEnviar(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    if (entrega.isPending) return;
    if (efectivo.trim() === '') {
      setErrorLocal('Escribe el efectivo que entregas');
      return;
    }
    const normalizado = normalizarMonto(efectivo);
    if (normalizado === null) {
      setErrorLocal('Escribe un monto con hasta 2 decimales (puede ser 0)');
      return;
    }
    setErrorLocal(undefined);
    entrega.mutate(
      { efectivoDeclarado: normalizado, observacion },
      {
        onSuccess: () => {
          onEntregada({ cajaId: caja.id ?? 0, efectivoDeclarado: normalizado });
          setEfectivo('');
          setObservacion('');
          entrega.reset();
          onCerrar();
        },
      },
    );
  }

  function cerrar() {
    if (entrega.isPending) return;
    setErrorLocal(undefined);
    entrega.reset();
    onCerrar();
  }

  return (
    <Dialogo abierto={abierto} titulo="Entregar caja" onCerrar={cerrar}>
      <form className="t-entrega" onSubmit={alEnviar} noValidate>
        <p className="t-entrega__esperado">Efectivo esperado {formatoSoles(String(esperado))}</p>
        <Campo etiqueta="Efectivo que entregas (S/)" {...(error !== undefined && { error })}>
          <input
            name="efectivoDeclarado"
            type="text"
            inputMode="decimal"
            autoComplete="off"
            ref={campo}
            placeholder="0.00"
            value={efectivo}
            onChange={(evento) => setEfectivo(evento.target.value)}
          />
        </Campo>
        <Campo etiqueta="Observación" ayuda="Opcional, hasta 200 letras">
          <input name="observacion" type="text" autoComplete="off" maxLength={200} value={observacion} onChange={(evento) => setObservacion(evento.target.value)} />
        </Campo>
        <div className="t-dialogo__acciones">
          <Boton onClick={cerrar} disabled={entrega.isPending}>Cancelar</Boton>
          <Boton type="submit" variante="primario" disabled={entrega.isPending}>Entregar</Boton>
        </div>
      </form>
    </Dialogo>
  );
}
