import { useSesion } from '@grifo/compartido/sesion';
import { Boton } from '@grifo/compartido/ui';
import { Navigate, useNavigate } from 'react-router';

/** Marcador de la venta (la parte 3b la completa): saluda al operador, nombra la terminal y deja salir. */
export function Venta() {
  const { estado, salir } = useSesion();
  const navegar = useNavigate();

  if (estado.tipo === 'cargando') return <p role="status" aria-busy="true" className="t-cargando">Cargando…</p>;
  if (estado.tipo === 'anonima') return <Navigate to="/" replace />;
  if (estado.tipo === 'pendiente') return <Navigate to="/espera" replace />;

  // Siempre se vuelve al ingreso, termine como termine el cierre de sesión en el servidor.
  const alSalir = () => {
    void salir()
      .catch(() => undefined)
      .finally(() => navegar('/', { replace: true }));
  };

  return (
    <main className="t-venta">
      <h1 className="t-venta__titulo">Hola, {estado.usuario.nombre}</h1>
      <p>{estado.terminal ? `Terminal ${estado.terminal.codigo}` : 'Sin terminal'}</p>
      <Boton onClick={alSalir}>Salir</Boton>
    </main>
  );
}
