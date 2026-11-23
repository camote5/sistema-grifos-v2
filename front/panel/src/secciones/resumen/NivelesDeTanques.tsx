import { Pastilla, formatoVolumen } from '@grifo/compartido/ui';
import { Link, useLocation } from 'react-router';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { SIN_DATO, decimal } from '../../componentes/texto';

const NIVELES = {
  NORMAL: { texto: 'Normal', tono: 'verde' },
  BAJO: { texto: 'Bajo', tono: 'ambar' },
  CRITICO: { texto: 'Crítico', tono: 'rojo' },
} as const;

export function NivelesDeTanques({ tanques }: { tanques: NonNullable<EstacionEnVivo['tanques']> }) {
  // «Ver tanques» conserva la estación elegida (?estacion=).
  const { search } = useLocation();
  return (
    <section aria-labelledby="resumen-tanques" className="g-tarjeta resumen-seccion">
      <div className="resumen-seccion__cabecera">
        <h3 id="resumen-tanques" className="g-tarjeta__titulo">
          Niveles de combustible
        </h3>
        <Link to={{ pathname: '/tanques', search }} className="resumen-enlace">
          Ver tanques
        </Link>
      </div>
      {tanques.length === 0 ? (
        <p>Sin tanques registrados</p>
      ) : (
        <ul className="resumen-lista resumen-lista--tanques">
          {/* Un tanque sin id no se puede identificar de forma estable: se omite. */}
          {tanques.flatMap((t) => {
            if (t.tanqueId === undefined) return [];
            const nivel = NIVELES[t.nivel as keyof typeof NIVELES] ?? { texto: t.nivel ?? SIN_DATO, tono: 'gris' as const };
            const unidad = t.unidad ?? 'GAL';
            const stock = decimal(t.stockGal);
            const capacidad = decimal(t.capacidadGal);
            const porcentaje = decimal(t.porcentaje);
            // Sin porcentaje (o sin capacidad) la barra queda en 0 %: no se inventa un nivel.
            const ancho = porcentaje === null ? 0 : Math.min(100, Math.max(0, Number(porcentaje)));
            const nivelEnTexto = porcentaje === null ? SIN_DATO : `${porcentaje} %`;
            const volumen =
              stock === null || capacidad === null
                ? SIN_DATO
                : `${formatoVolumen(stock, unidad)} de ${formatoVolumen(capacidad, unidad)}`;
            const detalle = volumen === SIN_DATO && porcentaje === null ? SIN_DATO : `${volumen} · ${nivelEnTexto}`;
            return [
              <li key={t.tanqueId} aria-label={`${t.tanque} ${t.producto}`} className="resumen-tanque">
                <div className="resumen-tanque__cabecera">
                  <span className="resumen-tanque__nombre">{`${t.tanque} · ${t.producto}`}</span>
                  <Pastilla tono={nivel.tono}>{nivel.texto}</Pastilla>
                </div>
                {/* Ancho por atributo SVG, no por `style`: la CSP no admite estilos en línea. */}
                <svg
                  role="img"
                  aria-label={`${t.producto}: ${nivelEnTexto}${porcentaje === null ? '' : `, nivel ${nivel.texto.toLowerCase()}`}`}
                  className="resumen-barra resumen-barra--fina"
                  preserveAspectRatio="none"
                >
                  <rect className="resumen-barra__pista" width="100%" height="100%" rx="6" />
                  <rect className={`resumen-barra__relleno resumen-barra__relleno--${t.nivel === 'CRITICO' ? 'critico' : t.nivel === 'BAJO' ? 'bajo' : t.nivel === 'NORMAL' ? 'normal' : 'neutro'}`} width={`${ancho}%`} height="100%" rx="6" />
                </svg>
                <span className="resumen-tanque__volumen">{detalle}</span>
              </li>,
            ];
          })}
        </ul>
      )}
    </section>
  );
}
