import { Pastilla, Tabla, formatoFechaHora } from '@grifo/compartido/ui';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Dinero } from '../../componentes/Dinero';
import { etiqueta } from '../../componentes/texto';

type Venta = NonNullable<EstacionEnVivo['ultimasVentas']>[number];
type VentaConId = Venta & { ventaId: number };

function tonoDelComprobante(estado: string | undefined) {
  if (estado === 'ACEPTADO') return 'verde';
  if (estado === 'RECHAZADO') return 'rojo';
  return 'ambar';
}

export function UltimasVentas({ ventas }: { ventas: Venta[] }) {
  return (
    <section aria-labelledby="resumen-ventas" className="resumen-seccion">
      <h3 id="resumen-ventas">Últimas ventas</h3>
      <Tabla<VentaConId>
        nombre="Últimas ventas"
        // Una venta sin id no se puede identificar de forma estable: se omite.
        filas={ventas.filter((v): v is VentaConId => v.ventaId !== undefined)}
        clave={(v) => v.ventaId}
        vacio="Todavía no hay ventas hoy"
        columnas={[
          { clave: 'hora', titulo: 'Hora', celda: (v) => (v.fechaHora ? formatoFechaHora(v.fechaHora) : '') },
          { clave: 'isla', titulo: 'Isla', celda: (v) => v.isla },
          { clave: 'operador', titulo: 'Operador', celda: (v) => v.operador },
          { clave: 'productos', titulo: 'Productos', celda: (v) => v.productos },
          { clave: 'total', titulo: 'Total', alinear: 'fin', celda: (v) => <Dinero valor={v.total} /> },
          { clave: 'medio', titulo: 'Medio de pago', celda: (v) => etiqueta(v.medioPago) },
          {
            clave: 'comprobante',
            titulo: 'Comprobante',
            celda: (v) =>
              v.comprobante ? (
                <>
                  <span>{v.comprobante}</span> <Pastilla tono={tonoDelComprobante(v.estadoComprobante)}>{etiqueta(v.estadoComprobante)}</Pastilla>
                </>
              ) : (
                <Pastilla>Sin comprobante</Pastilla>
              ),
          },
        ]}
      />
    </section>
  );
}
