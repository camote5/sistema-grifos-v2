import { Pastilla, formatoVolumen } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { SIN_DATO, decimal } from '../../componentes/texto';

const NIVELES = {
  NORMAL: { texto: 'Normal', tono: 'verde' },
  BAJO: { texto: 'Bajo', tono: 'ambar' },
  CRITICO: { texto: 'Crítico', tono: 'rojo' },
} as const;

export function NivelesDeTanques({ tanques }: { tanques: NonNullable<EstacionEnVivo['tanques']> }) {
  return (
    <section aria-labelledby="resumen-tanques" className="resumen-seccion">
      <h3 id="resumen-tanques">Niveles de tanques</h3>
      {tanques.length === 0 ? (
        <p>Sin tanques registrados</p>
      ) : (
        <ul className="resumen-lista">
          {/* Un tanque sin id no se puede identificar de forma estable: se omite. */}
          {tanques.flatMap((t) => {
            if (t.tanqueId === undefined) return [];
            const nivel = NIVELES[t.nivel as keyof typeof NIVELES] ?? { texto: t.nivel ?? SIN_DATO, tono: 'gris' as const };
            const unidad = t.unidad ?? 'GAL';
            const stock = decimal(t.stockGal);
            const capacidad = decimal(t.capacidadGal);
            const porcentaje = decimal(t.porcentaje);
            return [
              <li key={t.tanqueId} aria-label={`${t.tanque} ${t.producto}`} className="resumen-tanque">
                <div className="resumen-tanque__cabecera">
                  <strong>{t.tanque}</strong> <span>{t.producto}</span>
                  <Pastilla tono={nivel.tono}>{nivel.texto}</Pastilla>
                </div>
                <p className="resumen-tanque__volumen">
                  {stock === null || capacidad === null
                    ? `Volumen: ${SIN_DATO}`
                    : `${formatoVolumen(stock, unidad)} de ${formatoVolumen(capacidad, unidad)}`}
                </p>
                {porcentaje === null ? (
                  <span className="resumen-tanque__porcentaje">{`Nivel: ${SIN_DATO}`}</span>
                ) : (
                  <>
                    <meter min={0} max={100} value={Number(porcentaje)} aria-label={`Nivel de ${t.tanque}`}>
                      {porcentaje} %
                    </meter>
                    <span className="resumen-tanque__porcentaje">{porcentaje} %</span>
                  </>
                )}
              </li>,
            ];
          })}
        </ul>
      )}
    </section>
  );
}
