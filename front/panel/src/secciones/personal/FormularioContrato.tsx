import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import { useAccionesDePersonal } from '../../consultas/usePersonal';
import { TIPOS_DE_CONTRATO, planilla } from './etiquetas';

type Props = { trabajadorId: number; onCancelar: () => void; onRegistrado: () => void };
type Errores = Partial<Record<'cargo' | 'fechaInicio' | 'fechaFin', string | undefined>>;

/**
 * Registrar un contrato (4.24). La planilla no se elige: se muestra la que corresponde al tipo. Según el tipo, la fecha
 * de fin no va (plazo indeterminado), es opcional (tiempo parcial) u obligatoria. Lo demás lo decide la API (que no se
 * cruce con otro, el tope de 5 años) y su mensaje se muestra tal cual.
 */
export function FormularioContrato({ trabajadorId, onCancelar, onRegistrado }: Props) {
  const acciones = useAccionesDePersonal();
  const [tipo, setTipo] = useState('PLAZO_FIJO');
  const [cargo, setCargo] = useState('');
  const [fechaInicio, setFechaInicio] = useState('');
  const [fechaFin, setFechaFin] = useState('');
  const [observacion, setObservacion] = useState('');
  const [errores, setErrores] = useState<Errores>({});
  const [errorDeApi, setErrorDeApi] = useState<string | undefined>();
  const [pendiente, setPendiente] = useState(false);
  const elegido = TIPOS_DE_CONTRATO.find((t) => t.valor === tipo) ?? TIPOS_DE_CONTRATO[0]!;

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    setErrorDeApi(undefined);
    const encontrados: Errores = {
      ...(cargo.trim() === '' && { cargo: 'Indica el cargo.' }),
      ...(fechaInicio === '' && { fechaInicio: 'Indica la fecha de inicio.' }),
      ...(elegido.fin === 'obligatoria' && fechaFin === '' && { fechaFin: 'Indica la fecha de fin.' }),
      ...(elegido.fin !== 'prohibida' && fechaFin !== '' && fechaInicio !== '' && fechaFin < fechaInicio && {
        fechaFin: 'La fecha de fin no puede ser anterior a la de inicio.',
      }),
    };
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;
    setPendiente(true);
    try {
      await acciones.registrarContrato(trabajadorId, {
        tipo,
        cargo: cargo.trim(),
        fechaInicio,
        ...(elegido.fin !== 'prohibida' && fechaFin !== '' && { fechaFin }),
        ...(observacion.trim() !== '' && { observacion: observacion.trim() }),
      });
      onRegistrado();
    } catch (fallo) {
      setErrorDeApi(mensajeDeError(fallo, 'No se pudo registrar el contrato; inténtalo de nuevo'));
    } finally {
      setPendiente(false);
    }
  }

  const mensaje = (campo: keyof Errores) => (errores[campo] === undefined ? {} : { error: errores[campo] });
  const limpiar = (campo: keyof Errores) => setErrores((previos) => ({ ...previos, [campo]: undefined }));
  return (
    <form className="personal-correccion" noValidate onSubmit={(e) => void enviar(e)}>
      <Campo etiqueta="Tipo de contrato">
        <select name="tipo" value={tipo} onChange={(e) => setTipo(e.target.value)}>
          {TIPOS_DE_CONTRATO.map((t) => (
            <option key={t.valor} value={t.valor}>
              {t.nombre}
            </option>
          ))}
        </select>
      </Campo>
      <p className="personal-ayuda">{`Planilla: ${planilla(elegido.planilla).largo}`}</p>
      {tipo === 'LOCACION_SERVICIOS' && (
        <p role="note" className="panel-aviso">
          La locación de servicios es un contrato civil: no lleva horario, turnos ni control de asistencia. Programarle
          turnos o registrarle faltas puede hacer que se considere un contrato de trabajo.
        </p>
      )}
      {tipo === 'TIEMPO_PARCIAL' && (
        <p className="personal-ayuda">Tiempo parcial es una jornada de menos de 4 horas diarias, con o sin fecha de fin.</p>
      )}
      <Campo etiqueta="Cargo" {...mensaje('cargo')}>
        <input name="cargo" autoComplete="off" maxLength={60} value={cargo} onChange={(e) => { setCargo(e.target.value); limpiar('cargo'); }} />
      </Campo>
      <Campo etiqueta="Fecha de inicio" {...mensaje('fechaInicio')}>
        <input type="date" name="fechaInicio" required value={fechaInicio} onChange={(e) => { setFechaInicio(e.target.value); limpiar('fechaInicio'); }} />
      </Campo>
      {elegido.fin !== 'prohibida' && (
        <Campo etiqueta="Fecha de fin" {...(elegido.fin === 'opcional' && { ayuda: 'Opcional en tiempo parcial.' })} {...mensaje('fechaFin')}>
          <input
            type="date"
            name="fechaFin"
            required={elegido.fin === 'obligatoria'}
            {...(fechaInicio !== '' && { min: fechaInicio })}
            value={fechaFin}
            onChange={(e) => { setFechaFin(e.target.value); limpiar('fechaFin'); }}
          />
        </Campo>
      )}
      <Campo etiqueta="Observación" ayuda="Opcional.">
        <input name="observacion" autoComplete="off" maxLength={200} value={observacion} onChange={(e) => setObservacion(e.target.value)} />
      </Campo>
      {errorDeApi !== undefined && (
        <p role="alert" className="g-campo__error">
          {errorDeApi}
        </p>
      )}
      <div className="personal-botones">
        <Boton type="submit" variante="primario" disabled={pendiente}>
          Registrar
        </Boton>
        <Boton onClick={onCancelar}>Cancelar</Boton>
      </div>
    </form>
  );
}
