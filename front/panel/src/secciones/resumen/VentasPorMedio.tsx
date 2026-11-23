import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Dinero } from '../../componentes/Dinero';
import { etiqueta, porcentajes } from '../../componentes/texto';

const COLORES = ['uno', 'dos', 'tres', 'cuatro'] as const;

export function VentasPorMedio({ porMedio }: { porMedio: NonNullable<NonNullable<EstacionEnVivo['hoy']>['porMedioDePago']> }) {
  const medios = Object.entries(porMedio);
  // Solo presentación: los porcentajes salen de los montos y no cambian ningún monto mostrado.
  const partes = porcentajes(medios.map(([, monto]) => monto));
  const color = (i: number) => COLORES[i % COLORES.length];
  let acumulado = 0;
  const segmentos = medios.map(([medio], i) => {
    const inicio = acumulado;
    acumulado += partes[i] ?? 0;
    return { medio, inicio, ancho: partes[i] ?? 0, color: color(i) };
  });
  const resumen = medios.map(([medio], i) => `${etiqueta(medio).toLowerCase()} ${partes[i]} %`).join(', ');
  return (
    <section aria-labelledby="resumen-medios" className="g-tarjeta resumen-seccion">
      <h3 id="resumen-medios" className="g-tarjeta__titulo">
        Ventas por medio de pago
      </h3>
      {medios.length === 0 ? (
        <p>Sin ventas hoy</p>
      ) : (
        <>
          <svg role="img" aria-label={resumen.charAt(0).toUpperCase() + resumen.slice(1)} className="resumen-barra resumen-barra--apilada" preserveAspectRatio="none">
            {segmentos.map((s) => (
              <rect key={s.medio} className={`resumen-medio--${s.color}`} x={`${s.inicio}%`} width={`${s.ancho}%`} height="100%" />
            ))}
          </svg>
          <ul className="resumen-lista resumen-lista--medios">
            {medios.map(([medio, monto], i) => (
              <li key={medio} className="resumen-medio">
                <span className={`resumen-medio__muestra resumen-medio--${color(i)}`} aria-hidden="true" />
                <span className="resumen-medio__nombre">{etiqueta(medio)}</span>
                <span className="resumen-medio__porcentaje">{`${partes[i]} %`}</span>
                <strong className="resumen-medio__monto">
                  <Dinero valor={monto} />
                </strong>
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}
