import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import { useAccionesDePersonal } from '../../consultas/usePersonal';
import type { Jornada } from '../../consultas/usePersonal';

type CorregirJornadaProps = {
  jornada: Jornada;
  onCancelar: () => void;
  onCorregida: () => void;
};

type Errores = Partial<Record<'entrada' | 'salida' | 'motivo', string | undefined>>;

/** El valor de un `datetime-local` desde la hora de Lima que manda la API (`2026-11-20T06:02:00-05:00`): se recorta, no se calcula. */
const paraCampo = (iso: string | null | undefined): string => (iso == null ? '' : iso.slice(0, 16));

/**
 * Entrada, salida y motivo (obligatorio) de una jornada. Aquí solo se piden y se revisan los datos básicos;
 * la API decide el resto (jornada con sesión vigente, salida futura…) y su motivo se muestra tal cual.
 */
export function CorregirJornada({ jornada, onCancelar, onCorregida }: CorregirJornadaProps) {
  const acciones = useAccionesDePersonal();
  // La salida de una jornada abierta parte de la hora actual que mandó la API (`ahora`).
  const [entrada, setEntrada] = useState(paraCampo(jornada.entrada));
  const [salida, setSalida] = useState(paraCampo(jornada.salida ?? jornada.ahora));
  const [motivo, setMotivo] = useState('');
  const [errores, setErrores] = useState<Errores>({});
  const [errorDeApi, setErrorDeApi] = useState<string | undefined>();
  const [pendiente, setPendiente] = useState(false);

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setErrorDeApi(undefined);
    const encontrados: Errores = {
      ...(entrada === '' && { entrada: 'Indica la hora de entrada.' }),
      ...(salida === '' && { salida: 'Indica la hora de salida.' }),
      // Las dos son `AAAA-MM-DDTHH:mm` en hora de Lima: comparadas como texto dicen cuál va antes.
      ...(entrada !== '' && salida !== '' && salida < entrada && { salida: 'La salida no puede ser anterior a la entrada.' }),
      ...(motivo.trim() === '' && { motivo: 'Escribe el motivo de la corrección.' }),
      ...(motivo.trim().length > 200 && { motivo: 'El motivo admite hasta 200 caracteres.' }),
    };
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;

    setPendiente(true);
    try {
      await acciones.corregirJornada(jornada.id ?? 0, {
        entrada: `${entrada.slice(0, 16)}:00-05:00`,
        salida: `${salida.slice(0, 16)}:00-05:00`,
        motivo: motivo.trim(),
      });
      onCorregida();
    } catch (fallo) {
      setErrorDeApi(mensajeDeError(fallo, 'No se pudo corregir la jornada; inténtalo de nuevo'));
    } finally {
      setPendiente(false);
    }
  }

  const mensaje = (campo: keyof Errores) => (errores[campo] === undefined ? {} : { error: errores[campo] });
  return (
    <form className="personal-correccion" noValidate onSubmit={(e) => void enviar(e)}>
      <Campo etiqueta="Entrada" {...mensaje('entrada')}>
        <input
          type="datetime-local"
          name="entrada"
          value={entrada}
          onChange={(e) => {
            setEntrada(e.target.value);
            setErrores((previos) => ({ ...previos, entrada: undefined, salida: undefined }));
          }}
        />
      </Campo>
      <Campo etiqueta="Salida" {...mensaje('salida')}>
        <input
          type="datetime-local"
          name="salida"
          value={salida}
          onChange={(e) => {
            setSalida(e.target.value);
            setErrores((previos) => ({ ...previos, salida: undefined }));
          }}
        />
      </Campo>
      <Campo etiqueta="Motivo" ayuda="Queda registrado con quién corrigió." {...mensaje('motivo')}>
        <input
          name="motivo"
          autoComplete="off"
          value={motivo}
          onChange={(e) => {
            setMotivo(e.target.value);
            setErrores((previos) => ({ ...previos, motivo: undefined }));
          }}
        />
      </Campo>
      {errorDeApi !== undefined && (
        <p role="alert" className="g-campo__error">
          {errorDeApi}
        </p>
      )}
      <div className="personal-botones">
        <Boton type="submit" variante="primario" disabled={pendiente}>
          Guardar corrección
        </Boton>
        <Boton onClick={onCancelar}>Cancelar</Boton>
      </div>
    </form>
  );
}
