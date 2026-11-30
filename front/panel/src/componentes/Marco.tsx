import { exigir } from '@grifo/compartido/api';
import { EnVivoProvider } from '@grifo/compartido/en-vivo';
import { useSesion } from '@grifo/compartido/sesion';
import { Outlet, useNavigate } from 'react-router';
import { clienteApi } from '../consultas/cliente';
import { ChatProvider } from '../secciones/asistente/ChatProvider';
import { MenuPrincipal } from './MenuPrincipal';
import { Burbuja } from './petroia/Burbuja';

async function pedirTicket(): Promise<string> {
  const datos = exigir(await clienteApi().POST('/api/v1/auth/eventos/ticket'));
  const ticket = datos.ticket;
  if (!ticket) throw new Error('La API no entregó el ticket de avisos en vivo');
  return ticket;
}

/** Marco de las pantallas con sesión: menú lateral y, solo aquí, la conexión en vivo, la conversación con el asistente y su burbuja. */
export function Marco() {
  const { estado, salir } = useSesion();
  const navegar = useNavigate();
  const usuario = estado.tipo === 'activa' ? estado.usuario : {};

  // Siempre se vuelve al ingreso, termine como termine el cierre de sesión en el servidor.
  const alSalir = () => {
    void salir()
      .catch(() => undefined)
      .finally(() => navegar('/ingreso', { replace: true }));
  };

  return (
    <EnVivoProvider pedirTicket={pedirTicket}>
      {/* Una conversación por persona: con otra sesión el chat empieza de cero y nada queda en memoria. */}
      <ChatProvider key={estado.tipo === 'activa' ? `${estado.usuario.id ?? estado.usuario.username}` : ''}>
        <a className="panel-saltar" href="#contenido">
          Saltar al contenido
        </a>
        <div className="panel-pagina">
          <MenuPrincipal usuario={usuario} alSalir={alSalir} />
          <div className="panel-columna">
            <main id="contenido" className="panel-contenido">
              <Outlet />
            </main>
          </div>
        </div>
        {/* PetroIA en todas las pantallas (salvo la del asistente), sobre la misma conversación. */}
        <Burbuja />
      </ChatProvider>
    </EnVivoProvider>
  );
}
