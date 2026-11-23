import { Pastilla, Tabla, formatoVolumen } from '@grifo/compartido/ui';
import { Link } from 'react-router';
import type { EstacionEnVivo } from '../../consultas/useEstacionesEnVivo';
import { Dinero } from '../../componentes/Dinero';
import { SIN_DATO, decimal, etiqueta, horaDeLima } from '../../componentes/texto';

type Venta = NonNullable<EstacionEnVivo['ultimasVentas']>[number];
type VentaConId = Venta & { ventaId: number };

function tonoDelComprobante(estado: string | undefined) {
  if (estado === 'ACEPTADO') return 'verde';
  if (estado === 'RECHAZADO') return 'rojo';
  return 'ambar';
}

export function UltimasVentas({ ventas }: { ventas: Venta[] }) {
  return (
    <section aria-labelledby="resumen-ventas" className="g-tarjeta resumen-seccion">
      <div className="resumen-seccion__cabecera">
        <h3 id="resumen-ventas" className="g-tarjeta__titulo">
          Últimas transacciones
        </h3>
        <Link to="/comprobantes" className="resumen-enlace">
          Ver todas en Comprobantes
        </Link>
      </div>
      <Tabla<VentaConId>
        nombre="Últimas transacciones"
        // Una venta sin id no se puede identificar de forma estable: se omite.
        filas={ventas.filter((v): v is VentaConId => v.ventaId !== undefined)}
        clave={(v) => v.ventaId}
        vacio="Todavía no hay ventas hoy"
        columnas={[
          { clave: 'hora', titulo: 'Hora', encabezadoDeFila: true, celda: (v) => (v.fechaHora ? horaDeLima(v.fechaHora) : '') },
          { clave: 'isla', titulo: 'Isla', celda: (v) => v.isla },
          { clave: 'operador', titulo: 'Operador', celda: (v) => v.operador },
          { clave: 'combustible', titulo: 'Combustible', celda: (v) => v.productos },
          {
            clave: 'volumen',
            titulo: 'Volumen',
            alinear: 'fin',
            celda: (v) => {
              // La unidad la da la API; si la venta mezcla unidades no hay una sola cifra que mostrar.
              const cantidad = decimal(v.galones);
              if (cantidad === null) return '';
              return v.unidad ? formatoVolumen(cantidad, v.unidad) : SIN_DATO;
            },
          },
          { clave: 'monto', titulo: 'Monto', alinear: 'fin', celda: (v) => <Dinero valor={v.total} /> },
          { clave: 'pago', titulo: 'Pago', celda: (v) => etiqueta(v.medioPago) },
          { clave: 'comprobante', titulo: 'Comprobante', celda: (v) => v.comprobante ?? '' },
          {
            clave: 'sunat',
            titulo: 'SUNAT',
            celda: (v) =>
              v.comprobante ? (
                <Pastilla tono={tonoDelComprobante(v.estadoComprobante)}>{etiqueta(v.estadoComprobante)}</Pastilla>
              ) : (
                <Pastilla>Sin comprobante</Pastilla>
              ),
          },
        ]}
      />
    </section>
  );
}
