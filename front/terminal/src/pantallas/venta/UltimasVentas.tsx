import { Monto, Pastilla, formatoHora } from '@grifo/compartido/ui';
import type { EstadoDeEnvio } from '../../consultas/useEnvioDeVenta';
import type { VentaDeCaja, useVentasDeCaja } from '../../consultas/useVentasDeCaja';

type UltimasVentasProps = {
  /** La consulta de las ventas del turno (la pantalla la comparte con la revisión de «sin confirmar»). */
  consulta: ReturnType<typeof useVentasDeCaja>;
  /** Estado del envío: una venta por confirmar se ve arriba aunque aún no esté en la lista. */
  envio: EstadoDeEnvio;
};

const MEDIOS: Readonly<Record<string, string>> = { EFECTIVO: 'Efectivo', TARJETA: 'Tarjeta', BILLETERA: 'Billetera', CREDITO: 'Crédito' };

const combustibleDe = (venta: VentaDeCaja) => [...new Set((venta.items ?? []).map((i) => i.producto ?? ''))].join(' + ');
const medioDe = (venta: VentaDeCaja) => (venta.pagos ?? []).map((p) => MEDIOS[p.medio ?? ''] ?? p.medio ?? '').join(' + ');

/**
 * Últimas ventas del turno (prototipo Main): hora, combustible, pago y monto, las más nuevas primero. Una venta por
 * confirmar va arriba con su pastilla ámbar; las anuladas se rotulan. La actividad de la isla y el resumen de caja
 * son de la parte 3c.
 */
export function UltimasVentas({ consulta, envio }: UltimasVentasProps) {
  const ventas = consulta.data ?? [];
  // Si la lista ya trae la venta (la API la registró y solo se perdió la respuesta), no se repite como pendiente.
  const sinResolver = envio.tipo === 'por-confirmar' || envio.tipo === 'sin-confirmar' || (envio.tipo === 'enviando' && envio.intento > 1) ? envio : null;
  const pendiente = sinResolver !== null && !ventas.some((v) => v.uuid === sinResolver.uuid) ? sinResolver : null;

  return (
    <section className="t-ultimas" aria-labelledby="ultimas-ventas">
      <h2 id="ultimas-ventas" className="t-ultimas__titulo">Últimas ventas del turno</h2>
      {consulta.isError && <p role="alert" className="t-error">No se pudieron cargar las ventas del turno</p>}
      {ventas.length === 0 && pendiente === null ? (
        consulta.isSuccess && <p className="t-ultimas__vacio">Aún no hay ventas en este turno</p>
      ) : (
        <table className="t-ultimas__tabla" aria-labelledby="ultimas-ventas">
          <thead>
            <tr>
              <th scope="col">Hora</th>
              <th scope="col">Combustible</th>
              <th scope="col">Pago</th>
              <th scope="col" className="t-ultimas__monto">Monto</th>
            </tr>
          </thead>
          <tbody>
            {pendiente !== null && (
              <tr>
                <td>Ahora</td>
                <td>{pendiente.resumen}</td>
                <td><Pastilla tono="ambar">Por confirmar</Pastilla></td>
                <td className="t-ultimas__monto">—</td>
              </tr>
            )}
            {ventas.map((venta) => (
              <tr key={venta.id}>
                <td>{formatoHora(venta.fechaHora)}</td>
                <td>{combustibleDe(venta)}</td>
                <td>{venta.estado === 'ANULADA' ? <Pastilla tono="rojo">Anulada</Pastilla> : medioDe(venta)}</td>
                <td className="t-ultimas__monto"><Monto valor={String(venta.total ?? 0)} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}
