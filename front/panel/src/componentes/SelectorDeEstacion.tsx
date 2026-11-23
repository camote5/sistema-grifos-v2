import { Campo } from '@grifo/compartido/ui';
import { useEstacionElegida } from '../consultas/useEstacionElegida';

/** «Estación»: solo aparece si hay más de una; con una sola no hay nada que elegir. */
export function SelectorDeEstacion() {
  const { estaciones, elegida, elegir } = useEstacionElegida();
  if (elegida === undefined || estaciones.length < 2) return null;
  return (
    <Campo etiqueta="Estación">
      <select value={String(elegida.id)} onChange={(e) => elegir(Number(e.target.value))}>
        {estaciones.map((e) => (
          <option key={e.id} value={String(e.id)}>
            {e.nombre}
          </option>
        ))}
      </select>
    </Campo>
  );
}
