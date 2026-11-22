import { Monto, formatoVolumen } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { decimal } from './texto';

/** Variación contra ayer a la misma hora: flecha y texto, nunca solo color. */
function Variacion({ variacion }: { variacion: number | string | null | undefined }) {
  if (variacion === null || variacion === undefined) return <span>Sin datos de ayer</span>;
  const texto = decimal(variacion);
  const baja = texto.startsWith('-');
  const signo = baja ? texto : `+${texto}`;
  return (
    <span className={baja ? 'resumen-variacion resumen-variacion--baja' : 'resumen-variacion resumen-variacion--sube'}>
      <span aria-hidden="true">{baja ? '▼' : '▲'}</span> {`${signo} % vs ayer`}
    </span>
  );
}

export function Indicadores({ hoy }: { hoy: NonNullable<EstacionEnVivo['hoy']> }) {
  return (
    <section aria-labelledby="resumen-indicadores" className="resumen-seccion">
      <h3 id="resumen-indicadores" className="g-solo-lector">
        Indicadores de hoy
      </h3>
      <div className="resumen-tarjetas">
        <div className="resumen-tarjeta">
          <p className="resumen-tarjeta__titulo">Ventas de hoy</p>
          <p className="resumen-tarjeta__valor">{hoy.ventas ?? 0}</p>
        </div>
        <div className="resumen-tarjeta">
          <p className="resumen-tarjeta__titulo">Total</p>
          <p className="resumen-tarjeta__valor">
            <Monto valor={decimal(hoy.total)} />
          </p>
        </div>
        <div className="resumen-tarjeta">
          <p className="resumen-tarjeta__titulo">Volumen</p>
          <ul className="resumen-tarjeta__lista">
            {(hoy.volumenes ?? []).map((v) => (
              <li key={v.unidad}>{formatoVolumen(decimal(v.cantidad), v.unidad ?? '')}</li>
            ))}
          </ul>
        </div>
        <div className="resumen-tarjeta">
          <p className="resumen-tarjeta__titulo">Contra ayer a la misma hora</p>
          <p className="resumen-tarjeta__valor">
            <Variacion variacion={hoy.variacion} />
          </p>
        </div>
      </div>
    </section>
  );
}
