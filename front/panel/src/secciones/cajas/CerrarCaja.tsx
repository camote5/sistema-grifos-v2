import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useRef, useState } from 'react';
import type { SyntheticEvent } from 'react';
import { efectivoComoTexto, textoDeDiferencia, validarEfectivo } from '../../componentes/texto';
import type { Caja } from '../../consultas/useCajas';
import { useCerrarCaja } from '../../consultas/useCerrarCaja';

export type AvisoDeCierre = { tipo: 'ok' | 'error'; texto: string };

type CerrarCajaProps = {
  id: number;
  operadorNombre: string;
  /** El aviso vive en la página, no aquí: este formulario desaparece cuando la caja deja de estar entregada. */
  alTerminar: (aviso: AvisoDeCierre) => void;
};

/** «Cuadra exacto» / «sobran S/ x» / «faltan S/ x», con el signo que manda la API. */
function fraseDeCierre(cerrada: Caja, operadorNombre: string): string {
  const diferencia = textoDeDiferencia(cerrada.diferencia);
  const nombre = cerrada.operadorNombre ?? operadorNombre;
  if (diferencia === null) return `Caja de ${nombre} cerrada.`;
  const texto = diferencia === 'Cuadra' ? 'cuadra exacto' : diferencia.charAt(0).toLowerCase() + diferencia.slice(1);
  return `Caja de ${nombre} cerrada: ${texto}.`;
}

/** Contar y cerrar (ADMIN, caja entregada). El efectivo se valida al enviar y viaja como texto, nunca como número. */
export function CerrarCaja({ id, operadorNombre, alTerminar }: CerrarCajaProps) {
  const [efectivo, setEfectivo] = useState('');
  const [observacion, setObservacion] = useState('');
  const [error, setError] = useState<string | undefined>();
  const campo = useRef<HTMLInputElement>(null);
  const cerrar = useCerrarCaja();

  function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (cerrar.isPending) return;
    const mensaje = validarEfectivo(efectivo);
    setError(mensaje ?? undefined);
    if (mensaje !== null) {
      campo.current?.focus();
      return;
    }
    const nota = observacion.trim();
    cerrar.mutate(
      { id, efectivoContado: efectivoComoTexto(efectivo), ...(nota !== '' && { observacion: nota }) },
      {
        onSuccess: (cerrada) => alTerminar({ tipo: 'ok', texto: fraseDeCierre(cerrada, operadorNombre) }),
        onError: (fallo) =>
          alTerminar({
            tipo: 'error',
            texto: fallo instanceof ErrorDeApi ? fallo.detalle : 'No se pudo cerrar la caja; inténtalo de nuevo',
          }),
      },
    );
  }

  return (
    <form className="g-tarjeta caja-cierre" aria-labelledby="caja-cierre-titulo" noValidate onSubmit={enviar}>
      <h2 id="caja-cierre-titulo" className="g-tarjeta__titulo">
        Contar y cerrar la caja
      </h2>
      <p className="caja-cierre__ayuda">
        Cuenta el efectivo que entregó el operador. El sistema calcula la diferencia contra lo esperado.
      </p>
      <div className="caja-cierre__campos">
        <Campo etiqueta="Efectivo contado (S/)" {...(error !== undefined && { error })}>
          <input
            ref={campo}
            name="efectivoContado"
            inputMode="decimal"
            autoComplete="off"
            value={efectivo}
            onChange={(e) => {
              setEfectivo(e.target.value);
              setError(undefined);
            }}
          />
        </Campo>
        <Campo etiqueta="Observación">
          <input name="observacion" maxLength={200} autoComplete="off" value={observacion} onChange={(e) => setObservacion(e.target.value)} />
        </Campo>
      </div>
      <Boton type="submit" variante="primario" disabled={cerrar.isPending}>
        Cerrar caja
      </Boton>
    </form>
  );
}
