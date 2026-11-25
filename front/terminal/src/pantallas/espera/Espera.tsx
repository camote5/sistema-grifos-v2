import { exigir } from '@grifo/compartido/api';
import { EnVivoProvider, useAlRecibir, useEstadoDeConexion } from '@grifo/compartido/en-vivo';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton } from '@grifo/compartido/ui';
import { useEffect, useRef, useState } from 'react';
import { Navigate, useNavigate } from 'react-router';
import { clienteApi } from '../../consultas/cliente';

const RESPALDO_MS = 30_000;
const PERDIDO = 'Tu ingreso pendiente se perdió al recargar; vuelve a ingresar con tu PIN';

async function pedirTicket(): Promise<string> {
  const datos = exigir(await clienteApi().POST('/api/v1/auth/eventos/ticket'));
  if (!datos.ticket) throw new Error('La API no entregó el ticket de avisos en vivo');
  return datos.ticket;
}

const dosDigitos = (n: number) => String(n).padStart(2, '0');
const minutosYSegundos = (segundos: number) => `${dosDigitos(Math.floor(segundos / 60))}:${dosDigitos(segundos % 60)}`;

/**
 * Espera de la aprobación del administrador. El token pendiente solo vive en memoria: tras recargar se pierde y
 * se vuelve al PIN con un mensaje claro. Con `aprobada` o `rechazada` (aviso en vivo) y, por si el aviso se
 * pierde, cada 30 s, se le pregunta a la API; el gestor de sesión resuelve el resto (activa → venta; rechazada
 * → ingreso con el motivo).
 */
export function Espera() {
  const { estado } = useSesion();
  // «Cancelar» sale a propósito: no es un ingreso perdido por recargar.
  const cancelado = useRef(false);

  if (estado.tipo === 'cargando') return <p role="status" aria-busy="true" className="t-cargando">Cargando…</p>;
  if (estado.tipo === 'activa') return <Navigate to="/venta" replace />;
  if (estado.tipo === 'anonima') {
    const aviso = estado.aviso ?? (cancelado.current ? undefined : PERDIDO);
    return <Navigate to="/" replace state={aviso === undefined ? undefined : { aviso }} />;
  }
  return (
    <EnVivoProvider pedirTicket={pedirTicket}>
      <EsperaPendiente alCancelar={() => (cancelado.current = true)} />
    </EnVivoProvider>
  );
}

function EsperaPendiente({ alCancelar }: { alCancelar: () => void }) {
  const { confirmarAprobacion, salir } = useSesion();
  const navegar = useNavigate();
  const conexion = useEstadoDeConexion();
  const [segundos, setSegundos] = useState(0);

  // Con el aviso en vivo y, por si se pierde (conexión caída o llegó antes de suscribirse), cada 30 s.
  useAlRecibir(['aprobada', 'rechazada'], () => void confirmarAprobacion());
  useEffect(() => {
    const respaldo = setInterval(() => void confirmarAprobacion(), RESPALDO_MS);
    const reloj = setInterval(() => setSegundos((s) => s + 1), 1000);
    return () => {
      clearInterval(respaldo);
      clearInterval(reloj);
    };
  }, [confirmarAprobacion]);

  const enRespaldo = conexion === 'respaldo';
  const alCancelarIngreso = () => {
    alCancelar();
    void salir()
      .catch(() => undefined)
      .finally(() => navegar('/', { replace: true }));
  };

  return (
    <main className="t-espera">
      <span className="t-espera__reloj" aria-hidden="true">
        <svg width="44" height="44" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
          <circle cx="12" cy="12" r="9" />
          <path d="M12 7v5l3 2" />
        </svg>
      </span>
      <div role="status" className="t-espera__texto">
        <h1 className="t-espera__titulo">Tu ingreso está en proceso de aprobación</h1>
        <p>Avisamos al administrador. Apenas apruebe, esta pantalla se abre sola en la venta; no tienes que volver a escribir tu PIN.</p>
      </div>
      <p className="t-espera__contador">
        <span className={enRespaldo ? 't-espera__punto t-espera__punto--respaldo' : 't-espera__punto'} aria-hidden="true" />
        {enRespaldo ? 'Comprobando cada 30 s' : 'Esperando aviso en vivo'} · {minutosYSegundos(segundos)}
      </p>
      <Boton className="t-boton-grande" onClick={alCancelarIngreso}>
        Cancelar e ingresar con otra cuenta
      </Boton>
    </main>
  );
}
