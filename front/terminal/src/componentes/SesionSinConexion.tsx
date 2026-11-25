import { useSesion } from '@grifo/compartido/sesion';
import { Boton } from '@grifo/compartido/ui';

/**
 * La sesión no se pudo recuperar por la red (recarga sin conexión): en vez de pedir el PIN, que fallaría porque la
 * cuenta sigue ocupada, se espera. La sesión se reintenta sola al volver la red y con esperas crecientes.
 */
export function SesionSinConexion() {
  const { restaurar } = useSesion();
  return (
    <div className="t-reintento t-cargando">
      <p role="status">Sin conexión; recuperando tu sesión…</p>
      <Boton onClick={() => void restaurar()}>Reintentar</Boton>
    </div>
  );
}
