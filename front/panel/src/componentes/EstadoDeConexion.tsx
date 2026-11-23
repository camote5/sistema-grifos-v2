import { useEstadoDeConexion } from '@grifo/compartido/en-vivo';

/** Dice con texto (no solo color) si los avisos llegan en vivo o se consulta cada 30 s. */
export function EstadoDeConexion() {
  const estado = useEstadoDeConexion();
  const texto = estado === 'en-vivo' ? 'En vivo' : estado === 'respaldo' ? 'Respaldo: cada 30 s' : 'Conectando…';
  return (
    <p className={`panel-conexion panel-conexion--${estado}`} role="status">
      <span className="panel-conexion__punto" aria-hidden="true" />
      {texto}
    </p>
  );
}
