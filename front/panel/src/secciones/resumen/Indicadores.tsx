import { formatoVolumen } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Dinero } from '../../componentes/Dinero';
import { SIN_DATO, decimal } from '../../componentes/texto';

/** Variación contra ayer a la misma hora: flecha y texto, nunca solo color. */
function Variacion({ variacion }: { variacion: number | string | null | undefined }) {
  const texto = decimal(variacion);
  if (texto === null) return <span>Sin datos de ayer</span>;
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
          <p className="resumen-tarjeta__valor">{hoy.ventas ?? SIN_DATO}</p>
        </div>
        <div className="resumen-tarjeta">
          <p className="resumen-tarjeta__titulo">Total</p>
          <p className="resumen-tarjeta__valor">
            <Dinero valor={hoy.total} />
          </p>
        </div>
        <div className="resumen-tarjeta">
          <p className="resumen-tarjeta__titulo">Volumen</p>
          <ul className="resumen-tarjeta__lista">
            {/* Sin unidad no hay forma estable de identificar la fila: se omite. */}
            {(hoy.volumenes ?? []).flatMap((v) => {
              if (v.unidad === undefined) return [];
              const cantidad = decimal(v.cantidad);
              return [<li key={v.unidad}>{cantidad === null ? `${SIN_DATO} (${v.unidad})` : formatoVolumen(cantidad, v.unidad)}</li>];
            })}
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
