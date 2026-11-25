import { useEffect, useState } from 'react';
import { useLocation, useNavigate } from 'react-router';

/** El aviso que dejó la pantalla anterior en el estado de la navegación, si lo hay. */
function avisoDe(estado: unknown): string | undefined {
  const aviso = typeof estado === 'object' && estado !== null ? (estado as { aviso?: unknown }).aviso : undefined;
  return typeof aviso === 'string' && aviso !== '' ? aviso : undefined;
}

/**
 * Toma el aviso que trae la navegación (por ejemplo, el motivo de un rechazo) y lo limpia del historial: el
 * estado de la navegación sobrevive a las recargas, y el aviso no debe verlo quien venga después en una terminal
 * compartida. Devuelve el aviso y una función para ocultarlo.
 */
export function useAvisoDeNavegacion(): [string | undefined, () => void] {
  const ubicacion = useLocation();
  const navegar = useNavigate();
  const [aviso, setAviso] = useState(() => avisoDe(ubicacion.state));
  const delEstado = avisoDe(ubicacion.state);

  useEffect(() => {
    if (delEstado === undefined) return;
    setAviso(delEstado);
    void navegar({ pathname: ubicacion.pathname, search: ubicacion.search }, { replace: true, state: null });
  }, [delEstado, navegar, ubicacion.pathname, ubicacion.search]);

  return [aviso, () => setAviso(undefined)];
}
