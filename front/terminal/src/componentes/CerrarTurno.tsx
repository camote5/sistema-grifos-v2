import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Dialogo } from '@grifo/compartido/ui';
import { useNavigate } from 'react-router';
import { useCerrarTurno } from '../consultas/useJornada';
import { formatoDeTrabajado } from './BarraDeJornada';

type CerrarTurnoProps = {
  abierto: boolean;
  onCerrar: () => void;
  /** Número de la caja que sigue abierta, si la hay: se advierte y se ofrece entregarla primero. */
  cajaAbierta?: number;
  /** «Entregar caja» desde este diálogo (solo si hay caja abierta). */
  onEntregarCaja?: () => void;
};

/**
 * «Cerrar turno» (backend 4.14): confirma, cierra la jornada en la API (que también cierra la sesión) y sale; el
 * ingreso dice cuánto se trabajó. Sin conexión o con un 5xx el operador sigue dentro y se le pide reintentar.
 */
export function CerrarTurno({ abierto, onCerrar, cajaAbierta, onEntregarCaja }: CerrarTurnoProps) {
  const { salir } = useSesion();
  const navegar = useNavigate();
  const cierre = useCerrarTurno();

  const error =
    cierre.error === null
      ? undefined
      : cierre.error instanceof ErrorDeApi && cierre.error.estado < 500
        ? cierre.error.detalle
        : 'No se pudo cerrar el turno; revisa la conexión y reintenta';

  function cerrarTurno() {
    cierre.mutate(undefined, {
      onSuccess: (jornada) => {
        // La API ya cerró también la sesión: aquí solo se descarta la local y se vuelve al ingreso con el resumen.
        void salir(`Turno cerrado: trabajaste ${formatoDeTrabajado(jornada.minutosTrabajados ?? 0)}`).finally(() =>
          navegar('/', { replace: true }),
        );
      },
    });
  }

  function cerrarDialogo() {
    if (cierre.isPending) return;
    cierre.reset();
    onCerrar();
  }

  return (
    <Dialogo abierto={abierto} titulo="Cerrar turno" onCerrar={cerrarDialogo}>
      <p>Se cierra tu jornada y sales de la terminal</p>
      {cajaAbierta !== undefined && (
        <p role="status" className="t-banner t-banner--ambar">
          Tu caja #{cajaAbierta} sigue abierta: entrégala antes de cerrar el turno
        </p>
      )}
      {error !== undefined && <p role="alert" className="t-error">{error}</p>}
      <div className="t-dialogo__acciones">
        <Boton onClick={cerrarDialogo} disabled={cierre.isPending} autoFocus>Cancelar</Boton>
        {cajaAbierta !== undefined && onEntregarCaja !== undefined && (
          <Boton variante="primario" onClick={onEntregarCaja} disabled={cierre.isPending}>Entregar caja</Boton>
        )}
        <Boton variante="peligro" onClick={cerrarTurno} disabled={cierre.isPending}>
          {error === undefined ? 'Cerrar turno' : 'Reintentar'}
        </Boton>
      </div>
    </Dialogo>
  );
}
