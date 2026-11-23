import { Pastilla, Tabla, formatoFechaHora } from '@grifo/compartido/ui';
import { Link, useLocation } from 'react-router';
import { Dinero } from '../../componentes/Dinero';
import { textoDeDiferencia } from '../../componentes/texto';
import type { Caja } from '../../consultas/useCajas';

type TablaDeCajasProps = { cajas: Caja[]; vacio: string };

/** La diferencia en texto (no solo color): el signo lo manda la API. */
function Diferencia({ valor }: { valor: number | undefined }) {
  const texto = textoDeDiferencia(valor);
  if (texto === null) return <span>—</span>;
  const tono = texto === 'Cuadra' ? 'verde' : texto.startsWith('Faltan') ? 'rojo' : 'ambar';
  return <Pastilla tono={tono}>{texto}</Pastilla>;
}

function Opcional({ valor }: { valor: number | null | undefined }) {
  return valor == null ? <span>—</span> : <Dinero valor={valor} />;
}

/** Tabla de cajas; la columna Estación solo aparece si la lista trae más de una. «Ver» lleva la búsqueda actual al detalle. */
export function TablaDeCajas({ cajas, vacio }: TablaDeCajasProps) {
  const { search } = useLocation();
  const variasEstaciones = new Set(cajas.map((c) => c.estacionId)).size > 1;
  return (
    <Tabla
      nombre="Cajas"
      filas={cajas}
      clave={(c) => c.id ?? 0}
      vacio={vacio}
      columnas={[
        { clave: 'operador', titulo: 'Operador', encabezadoDeFila: true, celda: (c) => c.operadorNombre },
        ...(variasEstaciones ? [{ clave: 'estacion', titulo: 'Estación', celda: (c: Caja) => c.estacionCodigo }] : []),
        { clave: 'turno', titulo: 'Turno', celda: (c) => c.turno },
        { clave: 'abierta', titulo: 'Abierta', celda: (c) => (c.abiertoEn ? formatoFechaHora(c.abiertoEn) : '—') },
        { clave: 'ventas', titulo: 'Ventas', alinear: 'fin', celda: (c) => c.resumen?.ventas ?? 0 },
        { clave: 'total', titulo: 'Total', alinear: 'fin', celda: (c) => <Opcional valor={c.resumen?.total} /> },
        { clave: 'esperado', titulo: 'Efectivo esperado', alinear: 'fin', celda: (c) => <Opcional valor={c.efectivoEsperado} /> },
        { clave: 'declarado', titulo: 'Declarado', alinear: 'fin', celda: (c) => <Opcional valor={c.efectivoDeclarado} /> },
        { clave: 'contado', titulo: 'Contado', alinear: 'fin', celda: (c) => <Opcional valor={c.efectivoContado} /> },
        { clave: 'diferencia', titulo: 'Diferencia', celda: (c) => <Diferencia valor={c.diferencia} /> },
        {
          clave: 'ver',
          titulo: 'Detalle',
          celda: (c) => (
            <Link className="cajas-ver" to={{ pathname: `/cajas/${c.id}`, search }} aria-label={`Ver la caja de ${c.operadorNombre}`}>
              Ver
            </Link>
          ),
        },
      ]}
    />
  );
}
