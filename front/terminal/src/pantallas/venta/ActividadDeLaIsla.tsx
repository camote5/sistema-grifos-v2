import { useEstadoDeConexion } from '@grifo/compartido/en-vivo';
import { Pastilla, formatoHora, formatoSoles, formatoVolumen } from '@grifo/compartido/ui';
import type { PanelDeTerminal } from '../../consultas/usePanelDeTerminal';

type Surtidor = NonNullable<PanelDeTerminal['surtidores']>[number];

type ActividadDeLaIslaProps = { surtidores: Surtidor[] };

const ESTADOS: Readonly<Record<string, { texto: string; tono: 'verde' | 'rojo' | 'gris' }>> = {
  DISPONIBLE: { texto: 'Disponible', tono: 'verde' },
  FUERA_DE_SERVICIO: { texto: 'Fuera de servicio', tono: 'rojo' },
};

function Despacho({ despacho }: { despacho: Surtidor['ultimoDespacho'] }) {
  if (despacho == null) return <span className="t-actividad__detalle">Sin despachos hoy</span>;
  return (
    <span className="t-actividad__detalle">
      {formatoHora(despacho.fechaHora)} · {despacho.producto} · {formatoVolumen(String(despacho.galones ?? 0), despacho.unidad ?? '')} · {formatoSoles(String(despacho.monto ?? 0))}
    </span>
  );
}

/**
 * Actividad de la isla (prototipo Main): una fila por surtidor con su estado (siempre con texto, el color solo refuerza),
 * sus mangueras activas y su último despacho de hoy. El sistema no lee los surtidores en vivo: es lo último registrado.
 * El rótulo dice si el panel llega en tiempo real o por la consulta de respaldo cada 30 s.
 */
export function ActividadDeLaIsla({ surtidores }: ActividadDeLaIslaProps) {
  const conexion = useEstadoDeConexion();
  return (
    <section className="t-actividad" aria-labelledby="actividad-de-la-isla">
      <div className="t-actividad__cabeza">
        <h2 id="actividad-de-la-isla" className="t-actividad__titulo">Actividad de la isla</h2>
        {conexion === 'en-vivo' ? (
          <span className="t-actividad__canal t-actividad__canal--vivo">En tiempo real</span>
        ) : conexion === 'respaldo' ? (
          <span className="t-actividad__canal t-actividad__canal--respaldo">Respaldo: cada 30 s</span>
        ) : (
          <span className="t-actividad__canal">Conectando…</span>
        )}
      </div>
      {surtidores.length === 0 ? (
        <p className="t-ultimas__vacio">No hay surtidores en esta isla</p>
      ) : (
        <ul className="t-actividad__lista">
          {surtidores.map((surtidor) => {
            const estado = ESTADOS[surtidor.estado ?? ''] ?? { texto: surtidor.estado ?? '', tono: 'gris' as const };
            const mangueras = (surtidor.mangueras ?? []).filter((m) => m.activa).map((m) => `M${m.numero} · ${m.producto}`);
            return (
              <li key={surtidor.surtidorId} className="t-actividad__fila">
                <span className="t-actividad__datos">
                  <span className="t-actividad__codigo">{surtidor.codigo}</span>
                  {mangueras.map((m) => (
                    <span key={m} className="t-actividad__detalle">{m}</span>
                  ))}
                  <Despacho despacho={surtidor.ultimoDespacho} />
                </span>
                <Pastilla tono={estado.tono}>{estado.texto}</Pastilla>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
