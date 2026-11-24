import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { decimal, efectivoComoTexto, validarMonto } from '../../componentes/texto';
import { useCambiarLinea } from '../../consultas/useLinea';
import type { Linea } from '../../consultas/useLinea';
import { ESTADOS_DE_LINEA } from './etiquetas';

type Errores = Partial<Record<'estado' | 'limite' | 'motivo', string | undefined>>;

/** Cambiar el estado o el límite de la línea: siempre con motivo (queda en el historial). Solo el administrador. */
export function CambioDeLinea({ id, linea, alAvisar }: { id: number; linea: Linea; alAvisar: (aviso: Aviso) => void }) {
  const cambiar = useCambiarLinea(id);
  const [estado, setEstado] = useState('');
  const [limite, setLimite] = useState('');
  const [motivo, setMotivo] = useState('');
  const [errores, setErrores] = useState<Errores>({});
  const [general, setGeneral] = useState<string | undefined>();

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (cambiar.isPending) return;
    setGeneral(undefined);
    const encontrados: Errores = {};
    if (estado === '' && limite.trim() === '') encontrados.estado = 'Elige un estado o escribe un nuevo límite.';
    if (limite.trim() !== '') {
      const mensaje = validarMonto(limite, 'el límite');
      if (mensaje !== null) encontrados.limite = mensaje;
    }
    if (motivo.trim() === '') encontrados.motivo = 'Indica el motivo.';
    setErrores(encontrados);
    if (Object.keys(encontrados).length > 0) return;

    try {
      await cambiar.mutateAsync({
        motivo: motivo.trim(),
        ...(estado !== '' && { estado }),
        ...(limite.trim() !== '' && { limite: efectivoComoTexto(limite) }),
      });
      setEstado('');
      setLimite('');
      setMotivo('');
      alAvisar({ tipo: 'ok', texto: 'Línea de crédito actualizada.' });
    } catch (fallo) {
      setGeneral(mensajeDeError(fallo, 'No se pudo cambiar la línea; inténtalo de nuevo'));
    }
  }

  const error = (campo: keyof Errores) => (errores[campo] === undefined ? {} : { error: errores[campo] });

  return (
    <form className="g-tarjeta clientes-formulario" aria-label="Cambio de línea" noValidate onSubmit={(e) => void enviar(e)}>
      <h2 className="g-tarjeta__titulo">Cambio de línea</h2>
      <div className="clientes-campos">
        <Campo etiqueta="Estado" {...error('estado')}>
          <select
            name="estado"
            value={estado}
            onChange={(e) => {
              setEstado(e.target.value);
              setErrores((previos) => ({ ...previos, estado: undefined }));
            }}
          >
            <option value="">Sin cambio</option>
            {ESTADOS_DE_LINEA.map((e) => (
              <option key={e.codigo} value={e.codigo}>
                {e.nombre}
              </option>
            ))}
          </select>
        </Campo>
        <Campo etiqueta="Nuevo límite (S/)" {...error('limite')}>
          <input
            name="limite"
            inputMode="decimal"
            autoComplete="off"
            placeholder={decimal(linea.limite) ?? ''}
            value={limite}
            onChange={(e) => {
              setLimite(e.target.value);
              setErrores((previos) => ({ ...previos, limite: undefined }));
            }}
          />
        </Campo>
      </div>
      <Campo etiqueta="Motivo (obligatorio)" {...error('motivo')}>
        <input
          name="motivo"
          maxLength={200}
          autoComplete="off"
          value={motivo}
          onChange={(e) => {
            setMotivo(e.target.value);
            setErrores((previos) => ({ ...previos, motivo: undefined }));
          }}
        />
      </Campo>
      {general !== undefined && (
        <p role="alert" className="g-campo__error">
          {general}
        </p>
      )}
      <div className="clientes-botones">
        <Boton type="submit" variante="primario" disabled={cambiar.isPending}>
          Guardar cambio
        </Boton>
      </div>
    </form>
  );
}
