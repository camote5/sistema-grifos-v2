import { formatoFechaHora } from '@grifo/compartido/ui';
import { useEnviosSunat } from '../../consultas/useComprobantes';

/** Conteos de la cola de envíos a SUNAT (`/envios`); se mantienen al día con los eventos en vivo. */
export function Conteos({ estacionId, listo }: { estacionId: number | undefined; listo: boolean }) {
  const consulta = useEnviosSunat(estacionId, listo);
  const envios = consulta.data;

  return (
    <section aria-labelledby="comprobantes-envios" className="comprobantes-envios">
      <h2 id="comprobantes-envios" className="g-solo-lector">
        Envíos a SUNAT
      </h2>
      {envios === undefined ? (
        <p aria-busy={consulta.isPending}>{consulta.isError ? 'No se pudieron cargar los envíos' : 'Cargando envíos…'}</p>
      ) : (
        <dl className="comprobantes-conteos">
          <div>
            <dt>En cola</dt>
            <dd>{envios.enCola ?? 0}</dd>
          </div>
          <div>
            <dt>En duda</dt>
            <dd>{envios.enDuda ?? 0}</dd>
          </div>
          <div>
            <dt>Sin firmar</dt>
            <dd>{envios.sinFirmar ?? 0}</dd>
          </div>
          <div>
            <dt>Vencen pronto</dt>
            <dd>{envios.vencenPronto?.length ?? 0}</dd>
          </div>
          <div>
            <dt>Vencidos</dt>
            <dd>{envios.vencidos?.length ?? 0}</dd>
          </div>
          <div>
            <dt>Rechazados sin resolver</dt>
            <dd>{envios.rechazadosSinResolver ?? 0}</dd>
          </div>
        </dl>
      )}
      {envios?.colaDesde && (envios.enCola ?? 0) > 0 && (
        <p className="comprobantes-nota">Cola pendiente desde {formatoFechaHora(envios.colaDesde)}</p>
      )}
    </section>
  );
}
