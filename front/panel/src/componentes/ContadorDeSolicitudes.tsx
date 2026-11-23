import { useTotalDeSolicitudes } from '../consultas/useSolicitudes';

/** Insignia ámbar con los ingresos y equipos por atender; sin pendientes (o sin datos) no se dibuja. */
export function ContadorDeSolicitudes() {
  const total = useTotalDeSolicitudes();
  if (total === undefined || total <= 0) return null;
  return (
    <>
      <span className="g-solo-lector"> · </span>
      <span className="panel-menu__contador">
        {total}
        <span className="g-solo-lector"> pendientes</span>
      </span>
    </>
  );
}
