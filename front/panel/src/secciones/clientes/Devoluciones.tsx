import { Boton, Campo, Dialogo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { Dinero } from '../../componentes/Dinero';
import { etiqueta } from '../../componentes/texto';
import { useAccionesDePagos } from '../../consultas/usePagos';
import type { DevolucionDeCredito } from '../../consultas/usePagos';
import { DialogoDeAdjuntos, ListaDeDocumentos } from './Documentos';
import type { ObjetivoDeAdjunto } from './Documentos';
import { MEDIOS } from './etiquetas';

type DevolucionesProps = { clienteId: number; devoluciones: ReadonlyArray<DevolucionDeCredito>; esAdmin: boolean; alAvisar: (aviso: Aviso) => void };

function EstadoDeDevolucion({ d }: { d: DevolucionDeCredito }) {
  if (d.estado === 'REGISTRADA') {
    return (
      <span className="clientes-estado">
        <Pastilla tono="verde">Devuelta</Pastilla>
        <span>{`${etiqueta(d.medio)} ${d.referencia ?? ''}`.trim()}</span>
      </span>
    );
  }
  if (d.estado === 'CANCELADA') return <Pastilla tono="gris">Cancelada: se anuló el pago</Pastilla>;
  return <Pastilla tono="ambar">Por devolver</Pastilla>;
}

/** Devoluciones de comprobantes anulados. Registrarlas y adjuntar documentos es del administrador. */
export function Devoluciones({ clienteId, devoluciones, esAdmin, alAvisar }: DevolucionesProps) {
  const [registrando, setRegistrando] = useState<DevolucionDeCredito | undefined>();
  const [adjuntando, setAdjuntando] = useState<ObjetivoDeAdjunto | undefined>();
  if (devoluciones.length === 0) return null;

  return (
    <section aria-labelledby="clientes-devoluciones" className="g-tarjeta clientes-tabla">
      <h2 id="clientes-devoluciones" className="g-tarjeta__titulo">
        Devoluciones
      </h2>
      <Tabla<DevolucionDeCredito>
        nombre="Devoluciones"
        filas={devoluciones}
        clave={(d) => d.id ?? 0}
        columnas={[
          { clave: 'comprobante', titulo: 'Comprobante anulado', encabezadoDeFila: true, celda: (d) => d.comprobante ?? '—' },
          { clave: 'monto', titulo: 'Monto', alinear: 'fin', celda: (d) => <Dinero valor={d.monto} /> },
          { clave: 'estado', titulo: 'Estado', celda: (d) => <EstadoDeDevolucion d={d} /> },
          { clave: 'documentos', titulo: 'Documentos', celda: (d) => <ListaDeDocumentos clienteId={clienteId} adjuntos={d.adjuntos ?? []} alAvisar={alAvisar} /> },
          ...(esAdmin
            ? [
                {
                  clave: 'acciones',
                  titulo: 'Acciones',
                  celda: (d: DevolucionDeCredito) => (
                    <span className="clientes-acciones">
                      {d.estado === 'PENDIENTE' && (
                        <Boton variante="primario" aria-label={`Registrar devolución de ${d.comprobante}`} onClick={() => setRegistrando(d)}>
                          Registrar
                        </Boton>
                      )}
                      <Boton aria-label={`Adjuntar documentos a la devolución de ${d.comprobante}`} onClick={() => setAdjuntando({ de: 'devoluciones', registroId: d.id ?? 0 })}>
                        Adjuntar
                      </Boton>
                    </span>
                  ),
                },
              ]
            : []),
        ]}
      />
      {esAdmin && <DialogoDeAdjuntos clienteId={clienteId} objetivo={adjuntando} onCerrar={() => setAdjuntando(undefined)} alAvisar={alAvisar} />}
      {esAdmin && (
        <Dialogo abierto={registrando !== undefined} titulo="Registrar devolución" onCerrar={() => setRegistrando(undefined)}>
          {registrando !== undefined && (
            <FormularioDeDevolucion key={registrando.id} clienteId={clienteId} devolucion={registrando} onCerrar={() => setRegistrando(undefined)} alAvisar={alAvisar} />
          )}
        </Dialogo>
      )}
    </section>
  );
}

function FormularioDeDevolucion({
  clienteId,
  devolucion,
  onCerrar,
  alAvisar,
}: {
  clienteId: number;
  devolucion: DevolucionDeCredito;
  onCerrar: () => void;
  alAvisar: (aviso: Aviso) => void;
}) {
  const { registrarDevolucion } = useAccionesDePagos(clienteId);
  const [medio, setMedio] = useState('EFECTIVO');
  const [referencia, setReferencia] = useState('');
  const [error, setError] = useState<string | undefined>();

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (registrarDevolucion.isPending) return;
    setError(undefined);
    try {
      await registrarDevolucion.mutateAsync({
        devolucionId: devolucion.id ?? 0,
        medio,
        ...(referencia.trim() !== '' && { referencia: referencia.trim() }),
      });
      alAvisar({ tipo: 'ok', texto: 'Devolución registrada.' });
      onCerrar();
    } catch (fallo) {
      setError(mensajeDeError(fallo, 'No se pudo registrar la devolución; inténtalo de nuevo'));
    }
  }

  return (
    <form className="clientes-dialogo" noValidate onSubmit={(e) => void enviar(e)}>
      <p>{`Devolución de ${devolucion.comprobante ?? ''}.`}</p>
      <Campo etiqueta="Medio">
        <select name="medio" value={medio} onChange={(e) => setMedio(e.target.value)}>
          {MEDIOS.map((m) => (
            <option key={m.codigo} value={m.codigo}>
              {m.nombre}
            </option>
          ))}
        </select>
      </Campo>
      <Campo etiqueta="Referencia">
        <input name="referencia" maxLength={50} autoComplete="off" value={referencia} onChange={(e) => setReferencia(e.target.value)} />
      </Campo>
      {error !== undefined && (
        <p role="alert" className="g-campo__error">
          {error}
        </p>
      )}
      <div className="panel-eliminar__botones">
        <Boton onClick={onCerrar}>Cancelar</Boton>
        <Boton type="submit" variante="primario" disabled={registrarDevolucion.isPending}>
          Registrar devolución
        </Boton>
      </div>
    </form>
  );
}
