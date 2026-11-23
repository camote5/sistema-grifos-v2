import { Boton, Campo } from '@grifo/compartido/ui';
import { useEstacionElegida } from '../consultas/useEstacionElegida';

/**
 * «Estación»: solo aparece si hay más de una; con una sola no hay nada que elegir. Si la lista no llegó,
 * avisa (con «Reintentar») en vez de seguir en silencio con todas las estaciones.
 */
export function SelectorDeEstacion() {
  const { estaciones, elegida, elegir, falla, reintentar } = useEstacionElegida();
  if (falla) {
    return (
      <div role="alert" className="panel-error">
        <p>No se pudieron cargar las estaciones; se muestran todas.</p>
        <Boton onClick={reintentar}>Reintentar</Boton>
      </div>
    );
  }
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
