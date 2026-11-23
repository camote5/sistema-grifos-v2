import { Boton, Campo, Dialogo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { mensajeDeError, operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { Dinero } from '../../componentes/Dinero';
import { etiqueta, fechaOGuion } from '../../componentes/texto';
import { useAccionesDePagos } from '../../consultas/usePagos';
import type { PagoDeCredito } from '../../consultas/usePagos';
import { DialogoDeAdjuntos, ListaDeDocumentos } from './Documentos';
import type { ObjetivoDeAdjunto } from './Documentos';
import { soles } from './etiquetas';

type PagosProps = { clienteId: number; pagos: ReadonlyArray<PagoDeCredito>; esAdmin: boolean; alAvisar: (aviso: Aviso) => void };

/** Pagos aplicados al mes. Adjuntar documentos y anular son del administrador; el dueño solo ve y descarga. */
export function Pagos({ clienteId, pagos, esAdmin, alAvisar }: PagosProps) {
  const { anular } = useAccionesDePagos(clienteId);
  const [adjuntando, setAdjuntando] = useState<ObjetivoDeAdjunto | undefined>();
  const [anulando, setAnulando] = useState<PagoDeCredito | undefined>();

  return (
    <section aria-labelledby="clientes-pagos" className="g-tarjeta clientes-tabla">
      <h2 id="clientes-pagos" className="g-tarjeta__titulo">
        Pagos del mes
      </h2>
      <Tabla<PagoDeCredito>
        nombre="Pagos del mes"
        filas={pagos}
        clave={(p) => p.id ?? 0}
        vacio="Sin pagos aplicados a este mes."
        columnas={[
          { clave: 'fecha', titulo: 'Fecha', encabezadoDeFila: true, celda: (p) => fechaOGuion(p.fecha) },
          {
            clave: 'monto',
            titulo: 'Monto',
            alinear: 'fin',
            celda: (p) => (
              <>
                <Dinero valor={p.aplicadoAlMes ?? p.monto} />
                {p.aplicadoAlMes != null && p.aplicadoAlMes !== p.monto && <span className="clientes-nota">{`de ${soles(p.monto)}`}</span>}
              </>
            ),
          },
          { clave: 'medio', titulo: 'Medio', celda: (p) => etiqueta(p.medio) },
          {
            clave: 'referencia',
            titulo: 'Referencia',
            celda: (p) => (
              <>
                {p.referencia ?? ''}
                {p.anulado === true && <Pastilla tono="gris">{`Anulado: ${p.anuladoMotivo ?? ''}`}</Pastilla>}
              </>
            ),
          },
          {
            clave: 'documentos',
            titulo: 'Documentos',
            celda: (p) => <ListaDeDocumentos clienteId={clienteId} adjuntos={p.adjuntos ?? []} alAvisar={alAvisar} />,
          },
          ...(esAdmin
            ? [
                {
                  clave: 'acciones',
                  titulo: 'Acciones',
                  celda: (p: PagoDeCredito) =>
                    p.anulado === true ? null : (
                      <span className="clientes-acciones">
                        <Boton aria-label={`Adjuntar documentos al pago del ${fechaOGuion(p.fecha)}`} onClick={() => setAdjuntando({ de: 'pagos', registroId: p.id ?? 0 })}>
                          Adjuntar
                        </Boton>
                        <Boton variante="peligro" disabled={anular.isPending} aria-label={`Anular pago del ${fechaOGuion(p.fecha)}`} onClick={() => setAnulando(p)}>
                          Anular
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
        <Dialogo abierto={anulando !== undefined} titulo="Anular pago" onCerrar={() => setAnulando(undefined)}>
          {anulando !== undefined && (
            <FormularioDeAnulacion
              key={anulando.id}
              pago={anulando}
              pendiente={anular.isPending}
              onCerrar={() => setAnulando(undefined)}
              onAnular={(motivo) => {
                // El resultado queda en la zona de avisos de la página: la fila puede cambiar y el cuadro desaparecer.
                void operar(() => anular.mutateAsync({ pagoId: anulando.id ?? 0, motivo }), 'Pago anulado: la deuda volvió a subir.', alAvisar);
                setAnulando(undefined);
              }}
            />
          )}
        </Dialogo>
      )}
    </section>
  );
}

function FormularioDeAnulacion({
  pago,
  pendiente,
  onCerrar,
  onAnular,
}: {
  pago: PagoDeCredito;
  pendiente: boolean;
  onCerrar: () => void;
  onAnular: (motivo: string) => void;
}) {
  const [motivo, setMotivo] = useState('');
  const [error, setError] = useState<string | undefined>();
  function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (pendiente) return;
    if (motivo.trim() === '') {
      setError('Indica el motivo.');
      return;
    }
    onAnular(motivo.trim());
  }
  return (
    <form className="clientes-dialogo" noValidate onSubmit={enviar}>
      <p>{`¿Anular el pago de ${soles(pago.monto)}? La deuda volverá a subir y no se puede deshacer.`}</p>
      <Campo etiqueta="Motivo (obligatorio)" {...(error !== undefined && { error })}>
        <input
          name="motivo"
          maxLength={200}
          autoComplete="off"
          value={motivo}
          onChange={(e) => {
            setMotivo(e.target.value);
            setError(undefined);
          }}
        />
      </Campo>
      <div className="panel-eliminar__botones">
        <Boton onClick={onCerrar}>Cancelar</Boton>
        <Boton type="submit" variante="peligro" disabled={pendiente}>
          Anular pago
        </Boton>
      </div>
    </form>
  );
}
