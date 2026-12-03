import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { formatoSoles, formatoVolumen } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Dinero } from '../../componentes/Dinero';
import { SIN_DATO, decimal, promedio } from '../../componentes/texto';

type Detalle = { texto: string; tono?: 'sube' | 'baja' | 'alerta' };

/**
 * A qué pantalla lleva cada alerta de la estación (los textos son los de `MonitoreoService`). El orden importa: «faltan
 * los datos de la empresa: no se pueden emitir comprobantes» es de la empresa, no de comprobantes.
 */
const DESTINOS_DE_ALERTA: ReadonlyArray<readonly [RegExp, string]> = [
  [/empresa emisora|certificado digital/i, '/empresa'],
  [/comprobante|sunat/i, '/comprobantes'],
  [/\bcajas?\b/i, '/cajas'],
  [/estaci[oó]n bloqueada/i, '/estaciones'],
  [/cr[eé]dito/i, '/clientes'],
  [/nivel|stock|tanque/i, '/tanques'],
];

/** La pantalla donde se atiende una alerta, o `undefined` si el texto no deja saberlo (se pinta sin enlace). */
export function destinoDeAlerta(alerta: string): string | undefined {
  return DESTINOS_DE_ALERTA.find(([patron]) => patron.test(alerta))?.[1];
}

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

function detalleDeTicket(total: number | null | undefined, ventas: number | null | undefined): Detalle {
  const medio = total == null || ventas == null ? null : promedio(total, ventas);
  if (medio === null) return { texto: ventas === 0 ? 'Sin ventas todavía' : `Ticket promedio ${SIN_DATO}` };
  return { texto: `Ticket promedio ${formatoSoles(String(medio))}` };
}

function Tarjeta({ titulo, valor, detalle, children }: { titulo: string; valor: ReactNode; detalle?: Detalle; children?: ReactNode }) {
  return (
    <article className="g-tarjeta resumen-indicador">
      <h4 className="resumen-indicador__titulo">{titulo}</h4>
      <strong className="resumen-indicador__valor">{valor}</strong>
      {detalle !== undefined && (
        <span className={`resumen-indicador__detalle${detalle.tono ? ` resumen-indicador__detalle--${detalle.tono}` : ''}`}>
          {detalle.texto}
        </span>
      )}
      {children}
    </article>
  );
}

export function Indicadores({ hoy, alertas }: { hoy: NonNullable<EstacionEnVivo['hoy']>; alertas: string[] }) {
  // Con `volumenes` (por unidad) no se cae a `hoy.galones`, que suma unidades distintas.
  const volumenes = hoy.volumenes?.filter((v) => v.unidad != null);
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
      {alertas.length === 0 ? (
        <Tarjeta titulo="Alertas" valor={0} detalle={{ texto: 'Sin alertas' }} />
      ) : (
        <Tarjeta titulo="Alertas" valor={alertas.length}>
          {/* Una alerta por renglón, y cada una lleva a la pantalla donde se atiende: en el móvil se resuelve de un toque. */}
          <ul className="resumen-alertas">
            {alertas.map((alerta, i) => {
              const destino = destinoDeAlerta(alerta);
              return <li key={`${i}-${alerta}`}>{destino === undefined ? alerta : <Link to={destino}>{alerta}</Link>}</li>;
            })}
          </ul>
        </Tarjeta>
      )}
    </section>
  );
}
