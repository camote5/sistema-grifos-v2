import { Boton, Campo, Dialogo } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError, operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { descargarArchivo, useAccionesDePagos } from '../../consultas/usePagos';
import type { Adjunto } from '../../consultas/usePagos';
import { ACEPTA, AYUDA_DE_ADJUNTOS, validarAdjuntos } from './adjuntos';

/** Los documentos de un pago o devolución: cada uno se baja con la sesión (ADMIN y DUENO). */
export function ListaDeDocumentos({ clienteId, adjuntos, alAvisar }: { clienteId: number; adjuntos: ReadonlyArray<Adjunto>; alAvisar: (aviso: Aviso) => void }) {
  if (adjuntos.length === 0) return <span className="clientes-nota">—</span>;
  return (
    <span className="clientes-documentos">
      {adjuntos.map((a) => (
        <button
          key={a.id}
          type="button"
          className="clientes-documento"
          onClick={() =>
            void operar(
              () => descargarArchivo(`/api/v1/clientes/${clienteId}/documentos/${a.id}`, a.nombre ?? 'documento'),
              (nombre) => `Descargado «${nombre}».`,
              alAvisar,
            )
          }
        >
          {a.nombre}
        </button>
      ))}
    </span>
  );
}

export type ObjetivoDeAdjunto = { de: 'pagos' | 'devoluciones'; registroId: number };

/**
 * Cuadro único «Adjuntar documentos» (solo el administrador). Valida todos los archivos antes de subir
 * ninguno; luego los sube de uno en uno y dice cuáles no se pudieron adjuntar.
 */
export function DialogoDeAdjuntos({
  clienteId,
  objetivo,
  onCerrar,
  alAvisar,
}: {
  clienteId: number;
  objetivo: ObjetivoDeAdjunto | undefined;
  onCerrar: () => void;
  alAvisar: (aviso: Aviso) => void;
}) {
  return (
    <Dialogo abierto={objetivo !== undefined} titulo="Adjuntar documentos" onCerrar={onCerrar}>
      {objetivo !== undefined && (
        <Formulario key={`${objetivo.de}-${objetivo.registroId}`} clienteId={clienteId} objetivo={objetivo} onCerrar={onCerrar} alAvisar={alAvisar} />
      )}
    </Dialogo>
  );
}

function Formulario({
  clienteId,
  objetivo,
  onCerrar,
  alAvisar,
}: {
  clienteId: number;
  objetivo: ObjetivoDeAdjunto;
  onCerrar: () => void;
  alAvisar: (aviso: Aviso) => void;
}) {
  const { adjuntar } = useAccionesDePagos(clienteId);
  const [archivos, setArchivos] = useState<File[]>([]);
  const [claveDelInput, setClaveDelInput] = useState(0);
  const [error, setError] = useState<string | undefined>();

  async function subir(evento: SyntheticEvent) {
    evento.preventDefault();
    if (adjuntar.isPending) return;
    if (archivos.length === 0) {
      setError('Elige al menos un archivo.');
      return;
    }
    const mensaje = validarAdjuntos(archivos);
    if (mensaje !== null) {
      setError(mensaje);
      return;
    }
    const fallos: string[] = [];
    let subidos = 0;
    for (const archivo of archivos) {
      try {
        await adjuntar.mutateAsync({ ...objetivo, archivo });
        subidos += 1;
      } catch (fallo) {
        fallos.push(`${archivo.name} no se adjuntó: ${mensajeDeError(fallo, 'no se pudo subir')}`);
      }
    }
    if (fallos.length === 0) {
      alAvisar({ tipo: 'ok', texto: subidos === 1 ? 'Documento adjuntado.' : `${subidos} documentos adjuntados.` });
      onCerrar();
    } else {
      setError(fallos.join(' '));
      setArchivos([]);
      setClaveDelInput((n) => n + 1);
    }
  }

  return (
    <form className="clientes-dialogo" noValidate onSubmit={(e) => void subir(e)}>
      <Campo etiqueta="Archivos" ayuda={AYUDA_DE_ADJUNTOS}>
        <input
          key={claveDelInput}
          type="file"
          name="archivo"
          multiple
          accept={ACEPTA}
          onChange={(e) => {
            setArchivos([...(e.target.files ?? [])]);
            setError(undefined);
          }}
        />
      </Campo>
      {error !== undefined && (
        <p role="alert" className="g-campo__error">
          {error}
        </p>
      )}
      <div className="panel-eliminar__botones">
        <Boton onClick={onCerrar}>Cancelar</Boton>
        <Boton type="submit" variante="primario" disabled={adjuntar.isPending}>
          Subir
        </Boton>
      </div>
    </form>
  );
}
