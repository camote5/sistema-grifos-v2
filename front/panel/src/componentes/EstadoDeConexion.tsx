import { useEstadoDeConexion } from '@grifo/compartido/en-vivo';

/**
 * Avisa, con texto y no solo con color, cuando los datos NO llegan en vivo (se consulta cada 30 s o aún se conecta).
 * Mientras todo va bien no se ve nada: «En vivo» queda solo para los lectores de pantalla, y la región sigue en la
 * página para que el cambio a «Respaldo» se anuncie.
 */
export function EstadoDeConexion() {
  const estado = useEstadoDeConexion();
  if (estado === 'en-vivo') {
    return (
      <p className="g-solo-lector" role="status">
        En vivo
      </p>
    );
  }
  return (
    <p className={`panel-conexion panel-conexion--${estado}`} role="status">
      {estado === 'respaldo' ? 'Respaldo: cada 30 s' : 'Conectando…'}
    </p>
  );
}
