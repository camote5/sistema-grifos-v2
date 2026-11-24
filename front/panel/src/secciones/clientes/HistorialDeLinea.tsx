import { Tabla } from '@grifo/compartido/ui';
import { fechaOGuion } from '../../componentes/texto';
import type { HistorialDeLinea as Cambio } from '../../consultas/useLinea';
import { nombreDeEstado, soles } from './etiquetas';

function cambioDe(h: Cambio): string {
  const partes: string[] = [];
  if (h.estadoNuevo != null) partes.push(`${nombreDeEstado(h.estadoAnterior ?? undefined)} → ${nombreDeEstado(h.estadoNuevo)}`);
  if (h.limiteNuevo != null) partes.push(`Límite ${soles(h.limiteAnterior)} → ${soles(h.limiteNuevo)}`);
  return partes.join(' · ');
}

/** Los cambios de estado y de límite de la línea, del más nuevo al más viejo (como los manda la API). */
export function HistorialDeLinea({ historial }: { historial: ReadonlyArray<Cambio> }) {
  return (
    <section aria-labelledby="clientes-historial" className="g-tarjeta clientes-tabla">
      <h2 id="clientes-historial" className="g-tarjeta__titulo">
        Historial de la línea
      </h2>
      <Tabla
        nombre="Historial de la línea"
        filas={historial.map((h, indice) => ({ ...h, indice }))}
        clave={(h) => h.indice}
        vacio="Sin cambios."
        columnas={[
          { clave: 'fecha', titulo: 'Fecha', encabezadoDeFila: true, celda: (h) => fechaOGuion(h.en) },
          { clave: 'cambio', titulo: 'Cambio', celda: cambioDe },
          { clave: 'motivo', titulo: 'Motivo', celda: (h) => h.motivo ?? '—' },
          { clave: 'por', titulo: 'Por', celda: (h) => (h.porSistema ? 'Sistema' : 'Administrador') },
        ]}
      />
    </section>
  );
}
