import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import type { Ramal } from '../../consultas/useIslas';

type FormularioMangueraProps = {
  ramales: Ramal[];
  /** Texto del botón: «Agregar manguera» o «Reasignar». */
  boton: string;
  ocupado: boolean;
  alEnviar: (ramalId: number) => Promise<void>;
};

/** Elegir un ramal libre (agregar o reasignar una manguera): el número de la manguera lo pone la API. */
export function FormularioManguera({ ramales, boton, ocupado, alEnviar }: FormularioMangueraProps) {
  const [ramalId, setRamalId] = useState('');
  const [error, setError] = useState<string | undefined>();

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (ocupado) return;
    if (ramalId === '') {
      setError('Elige un ramal');
      return;
    }
    await alEnviar(Number(ramalId));
    setRamalId('');
  }

  return (
    <form className="islas-ramal" noValidate onSubmit={(e) => void enviar(e)}>
      <Campo etiqueta="Ramal libre" {...(error !== undefined && { error })}>
        <select
          name="ramal"
          value={ramalId}
          onChange={(e) => {
            setRamalId(e.target.value);
            setError(undefined);
          }}
        >
          <option value="">Elige un ramal</option>
          {ramales.map((ramal) => (
            <option key={ramal.id} value={String(ramal.id)}>
              {`${ramal.codigo} · ${ramal.productoNombre} · tanque ${ramal.tanqueCodigo}`}
            </option>
          ))}
        </select>
      </Campo>
      <Boton type="submit" disabled={ocupado}>
        {boton}
      </Boton>
    </form>
  );
}
