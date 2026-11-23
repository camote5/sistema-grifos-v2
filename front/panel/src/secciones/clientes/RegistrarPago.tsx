import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { decimal, efectivoComoTexto, validarMonto } from '../../componentes/texto';
import { useAccionesDePagos } from '../../consultas/usePagos';
import { ACEPTA, AYUDA_DE_ADJUNTOS, validarAdjuntos } from './adjuntos';
import { MEDIOS, soles } from './etiquetas';

type Errores = Partial<Record<'monto' | 'archivos', string | undefined>>;

/**
 * «Registrar pago» (solo el administrador). Un uuid por pago: un doble clic o un reintento tras un fallo
 * de red no lo registra dos veces. Los archivos se validan antes de enviar nada; el pago va primero y los
 * documentos se suben después (si uno falla, el pago queda y se dice cuál adjuntar luego).
 */
export function RegistrarPago({ clienteId, deuda, alAvisar }: { clienteId: number; deuda: number | undefined; alAvisar: (aviso: Aviso) => void }) {
  const { registrar, adjuntar } = useAccionesDePagos(clienteId);
  const [uuid, setUuid] = useState(() => crypto.randomUUID());
  const [monto, setMonto] = useState('');
  const [medio, setMedio] = useState('EFECTIVO');
  const [referencia, setReferencia] = useState('');
  const [observacion, setObservacion] = useState('');
  const [archivos, setArchivos] = useState<File[]>([]);
  const [claveDelInput, setClaveDelInput] = useState(0);
  const [errores, setErrores] = useState<Errores>({});
  const [general, setGeneral] = useState<string | undefined>();
  const [enviando, setEnviando] = useState(false);

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (enviando) return;
    setGeneral(undefined);
    const encontrados: Errores = {
      monto: validarMonto(monto, 'el monto', { positivo: true }) ?? undefined,
      archivos: validarAdjuntos(archivos) ?? undefined,
    };
    setErrores(encontrados);
    if (encontrados.monto !== undefined || encontrados.archivos !== undefined) return;

    setEnviando(true);
    try {
      const pago = await registrar.mutateAsync({
        monto: efectivoComoTexto(monto),
        medio,
        uuid,
        ...(referencia.trim() !== '' && { referencia: referencia.trim() }),
        ...(observacion.trim() !== '' && { observacion: observacion.trim() }),
      });
      // El pago ya quedó: un adjunto que falla se avisa aparte y el pago no se vuelve a enviar.
      const fallos: string[] = [];
      for (const archivo of archivos) {
        try {
          await adjuntar.mutateAsync({ de: 'pagos', registroId: pago.id ?? 0, archivo });
        } catch (fallo) {
          fallos.push(`${archivo.name} no se adjuntó: ${mensajeDeError(fallo, 'no se pudo subir')}. Puedes adjuntarlo después.`);
        }
      }
      setUuid(crypto.randomUUID());
      setMonto('');
      setReferencia('');
      setObservacion('');
      setArchivos([]);
      setClaveDelInput((n) => n + 1);
      if (fallos.length > 0) setGeneral(fallos.join(' '));
      alAvisar({ tipo: 'ok', texto: `Pago de ${soles(pago.monto)} registrado.` });
    } catch (fallo) {
      setGeneral(mensajeDeError(fallo, 'No se pudo registrar el pago; inténtalo de nuevo'));
    } finally {
      setEnviando(false);
    }
  }

  return (
    <form className="g-tarjeta clientes-formulario" aria-label="Registrar pago" noValidate onSubmit={(e) => void enviar(e)}>
      <h2 className="g-tarjeta__titulo">Registrar pago</h2>
      <div className="clientes-campos">
        <Campo etiqueta="Monto (S/)" {...(errores.monto !== undefined && { error: errores.monto })}>
          <input
            name="monto"
            inputMode="decimal"
            autoComplete="off"
            placeholder={decimal(deuda) ?? ''}
            value={monto}
            onChange={(e) => {
              setMonto(e.target.value);
              setErrores((previos) => ({ ...previos, monto: undefined }));
            }}
          />
        </Campo>
        <Campo etiqueta="Medio">
          <select name="medio" value={medio} onChange={(e) => setMedio(e.target.value)}>
            {MEDIOS.map((m) => (
              <option key={m.codigo} value={m.codigo}>
                {m.nombre}
              </option>
            ))}
          </select>
        </Campo>
      </div>
      <Campo etiqueta="Referencia">
        <input name="referencia" maxLength={50} autoComplete="off" placeholder="N.° de operación" value={referencia} onChange={(e) => setReferencia(e.target.value)} />
      </Campo>
      <Campo etiqueta="Observación">
        <input name="observacion" maxLength={200} autoComplete="off" value={observacion} onChange={(e) => setObservacion(e.target.value)} />
      </Campo>
      <Campo
        etiqueta="Documentos firmados (opcional)"
        ayuda={`${AYUDA_DE_ADJUNTOS} Se pueden agregar después.`}
        {...(errores.archivos !== undefined && { error: errores.archivos })}
      >
        <input
          key={claveDelInput}
          type="file"
          name="archivo"
          multiple
          accept={ACEPTA}
          onChange={(e) => {
            setArchivos([...(e.target.files ?? [])]);
            setErrores((previos) => ({ ...previos, archivos: undefined }));
          }}
        />
      </Campo>
      {general !== undefined && (
        <p role="alert" className="g-campo__error">
          {general}
        </p>
      )}
      <div className="clientes-botones">
        <Boton type="submit" variante="primario" disabled={enviando}>
          Registrar pago
        </Boton>
      </div>
    </form>
  );
}
