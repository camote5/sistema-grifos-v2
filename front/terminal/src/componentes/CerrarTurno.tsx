import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Dialogo } from '@grifo/compartido/ui';
import { useEffect, useRef, useState } from 'react';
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
  // Desde que la API cerró la jornada hasta que se sale, el diálogo no admite otro toque (cierre.isPending ya es false).
  const [saliendo, setSaliendo] = useState(false);
  const cancelar = useRef<HTMLButtonElement>(null);
  // `Dialogo` abre con showModal() (enfoca «Cerrar»); aquí se pasa el foco a la acción segura, ya con el diálogo abierto.
  useEffect(() => {
    if (abierto) cancelar.current?.focus();
  }, [abierto]);

  const error =
    cierre.error === null || saliendo
      ? undefined
      : cierre.error instanceof ErrorDeApi && cierre.error.estado < 500
        ? cierre.error.detalle
        : 'No se pudo cerrar el turno; revisa la conexión y reintenta';

  function salirDelTurno(aviso: string) {
    setSaliendo(true);
    // La API ya cerró también la sesión: aquí solo se descarta la local y se vuelve al ingreso con el resumen.
    void salir(aviso).finally(() => navegar('/', { replace: true }));
  }

  function cerrarTurno() {
    if (saliendo) return;
    cierre.mutate(undefined, {
      onSuccess: (jornada) => salirDelTurno(`Turno cerrado: trabajaste ${formatoDeTrabajado(jornada.minutosTrabajados ?? 0)}`),
      onError: (causa) => {
        // Si la respuesta del cierre se perdió y se reintenta, la jornada (y la sesión) ya estaban cerradas: 401, 404 o 422.
        if (causa instanceof ErrorDeApi && [401, 404, 422].includes(causa.estado)) salirDelTurno('Turno cerrado');
      },
    });
  }

  function cerrarDialogo() {
    if (cierre.isPending || saliendo) return;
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
        <Boton ref={cancelar} onClick={cerrarDialogo} disabled={cierre.isPending || saliendo}>Cancelar</Boton>
        {cajaAbierta !== undefined && onEntregarCaja !== undefined && (
          <Boton variante="primario" onClick={onEntregarCaja} disabled={cierre.isPending || saliendo}>Entregar caja</Boton>
        )}
        <Boton variante="peligro" onClick={cerrarTurno} disabled={cierre.isPending || saliendo}>
          {error === undefined ? 'Cerrar turno' : 'Reintentar'}
        </Boton>
      </div>
    </Dialogo>
  );
}
