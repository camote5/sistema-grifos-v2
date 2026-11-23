import type { ReactNode } from 'react';
import { formatoSoles, formatoVolumen } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Dinero } from '../../componentes/Dinero';
import { SIN_DATO, decimal, promedio } from '../../componentes/texto';

type Detalle = { texto: string; tono?: 'sube' | 'baja' | 'alerta' };

/** Variación contra ayer a la misma hora: flecha y texto, nunca solo color. */
function detalleDeVariacion(variacion: number | string | null | undefined): Detalle {
  const texto = decimal(variacion);
  if (texto === null) return { texto: 'Sin datos de ayer' };
  const baja = texto.startsWith('-');
  return {
    texto: `${baja ? '▼' : '▲'} ${baja ? texto : `+${texto}`} % frente a ayer a esta hora`,
    tono: baja ? 'baja' : 'sube',
  };
}

function detalleDeTicket(total: number | undefined, ventas: number | undefined): Detalle {
  const medio = total === undefined || ventas === undefined ? null : promedio(total, ventas);
  if (medio === null) return { texto: ventas === 0 ? 'Sin ventas todavía' : `Ticket promedio ${SIN_DATO}` };
  return { texto: `Ticket promedio ${formatoSoles(String(medio))}` };
}

function Tarjeta({ titulo, valor, detalle }: { titulo: string; valor: ReactNode; detalle: Detalle }) {
  return (
    <article className="g-tarjeta resumen-indicador">
      <h4 className="resumen-indicador__titulo">{titulo}</h4>
      <strong className="resumen-indicador__valor">{valor}</strong>
      <span className={`resumen-indicador__detalle${detalle.tono ? ` resumen-indicador__detalle--${detalle.tono}` : ''}`}>
        {detalle.texto}
      </span>
    </article>
  );
}

export function Indicadores({ hoy, alertas }: { hoy: NonNullable<EstacionEnVivo['hoy']>; alertas: string[] }) {
  // Con `volumenes` (por unidad) no se cae a `hoy.galones`, que suma unidades distintas.
  const volumenes = hoy.volumenes?.filter((v) => v.unidad !== undefined);
  const galones = volumenes ? (volumenes.find((v) => v.unidad === 'GAL')?.cantidad ?? 0) : hoy.galones;
  const gnv = decimal(volumenes?.find((v) => v.unidad === 'M3')?.cantidad);
  const galonesTexto = decimal(galones);
  return (
    <section aria-labelledby="resumen-indicadores" className="resumen-indicadores">
      <h3 id="resumen-indicadores" className="g-solo-lector">
        Indicadores de hoy
      </h3>
      <Tarjeta titulo="Ventas de hoy" valor={<Dinero valor={hoy.total} />} detalle={detalleDeVariacion(hoy.variacion)} />
      <Tarjeta titulo="Transacciones" valor={hoy.ventas ?? SIN_DATO} detalle={detalleDeTicket(hoy.total, hoy.ventas)} />
      <Tarjeta
        titulo="Volumen despachado"
        valor={galonesTexto === null ? SIN_DATO : formatoVolumen(galonesTexto, 'GAL')}
        detalle={{ texto: gnv === null ? '' : `y ${formatoVolumen(gnv, 'M3')} de GNV` }}
      />
      <Tarjeta
        titulo="Alertas"
        valor={alertas.length}
        detalle={alertas.length === 0 ? { texto: 'Sin alertas' } : { texto: alertas.join(' · '), tono: 'alerta' }}
      />
    </section>
  );
}
