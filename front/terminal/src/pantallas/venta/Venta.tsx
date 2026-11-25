import { EnVivoProvider } from '@grifo/compartido/en-vivo';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, formatoHora } from '@grifo/compartido/ui';
import { Navigate, useNavigate } from 'react-router';
import { CabeceraDeTerminal } from '../../componentes/CabeceraDeTerminal';
import { useEnvioDeVenta } from '../../consultas/useEnvioDeVenta';
import { pedirTicket } from '../../consultas/pedirTicket';
import { usePanelDeTerminal } from '../../consultas/usePanelDeTerminal';
import { AbrirCaja } from './AbrirCaja';
import { FormularioDeVenta } from './FormularioDeVenta';
import { UltimasVentas } from './UltimasVentas';

/**
 * Venta de la terminal (prototipo Main): cabecera, «Nueva venta» (abrir caja o formulario) y, a un lado, las
 * últimas ventas del turno. El resumen de caja, la actividad de la isla y la entrega de caja son de la parte 3c.
 */
export function Venta() {
  const { estado } = useSesion();

  if (estado.tipo === 'cargando') return <p role="status" aria-busy="true" className="t-cargando">Cargando…</p>;
  if (estado.tipo === 'anonima') return <Navigate to="/" replace />;
  if (estado.tipo === 'pendiente') return <Navigate to="/espera" replace />;

  return (
    <EnVivoProvider pedirTicket={pedirTicket}>
      <VentaDelOperador />
    </EnVivoProvider>
  );
}

function VentaDelOperador() {
  const { salir } = useSesion();
  const navegar = useNavigate();
  const panel = usePanelDeTerminal();
  const envio = useEnvioDeVenta();

  // Siempre se vuelve al ingreso, termine como termine el cierre de sesión en el servidor.
  const alSalir = () => {
    void salir()
      .catch(() => undefined)
      .finally(() => navegar('/', { replace: true }));
  };

  if (panel.isPending) return <p role="status" aria-busy="true" className="t-cargando">Cargando…</p>;
  if (panel.isError) {
    return (
      <div className="t-reintento t-cargando">
        <p role="alert" className="t-error">No se pudo cargar la terminal; inténtalo de nuevo.</p>
        <Boton onClick={() => void panel.refetch()}>Reintentar</Boton>
        <Boton onClick={alSalir}>Salir</Boton>
      </div>
    );
  }

  const datos = panel.data;
  const caja = datos.caja;
  const bloqueada = datos.estacionBloqueada === true;

  return (
    <div className="t-venta">
      <CabeceraDeTerminal
        terminal={datos.terminal ?? {}}
        operador={datos.operador?.nombre ?? ''}
        onSalir={alSalir}
      />
      <div className="t-venta__cuerpo">
        <main className="t-venta__principal">
          <div className="t-venta__titulo">
            <h1>Nueva venta</h1>
            {caja != null && <span className="t-venta__caja">Caja #{caja.id} · abierta a las {formatoHora(caja.abiertoEn)}</span>}
          </div>
          {bloqueada && <p role="alert" className="t-error">Estación bloqueada: {datos.bloqueoMotivo ?? 'sin motivo indicado'}</p>}
          {caja == null ? <AbrirCaja bloqueada={bloqueada} /> : <FormularioDeVenta combustibles={datos.combustibles ?? []} bloqueada={bloqueada} envio={envio} />}
        </main>
        {caja != null && (
          <aside className="t-venta__lateral" aria-label="Turno">
            <UltimasVentas cajaId={caja.id} envio={envio.estado} />
          </aside>
        )}
      </div>
    </div>
  );
}
