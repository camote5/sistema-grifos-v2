import { EnVivoProvider, useAlRecibir, useEnVivo } from '@grifo/compartido/en-vivo';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Dialogo, formatoHora, formatoSoles } from '@grifo/compartido/ui';
import { useEffect, useRef, useState } from 'react';
import { Navigate, useNavigate } from 'react-router';
import { SesionSinConexion } from '../../componentes/SesionSinConexion';
import { CabeceraDeTerminal } from '../../componentes/CabeceraDeTerminal';
import { CerrarTurno } from '../../componentes/CerrarTurno';
import { useEnvioDeVenta } from '../../consultas/useEnvioDeVenta';
import { pedirTicket } from '../../consultas/pedirTicket';
import { CLAVE_PANEL, usePanelDeTerminal } from '../../consultas/usePanelDeTerminal';
import { useVentasDeCaja } from '../../consultas/useVentasDeCaja';
import { olvidarAvisoDeRecarga, tomarAvisoDeRecarga } from '../../consultas/ventaPendiente';
import { useAvisoDePrecio } from '../../consultas/useAvisoDePrecio';
import { AbrirCaja } from './AbrirCaja';
import { ActividadDeLaIsla } from './ActividadDeLaIsla';
import { EntregarCaja } from './EntregarCaja';
import { ResumenDeCaja } from './ResumenDeCaja';
import { FormularioDeVenta } from './FormularioDeVenta';
import { UltimasVentas } from './UltimasVentas';

/**
 * Venta de la terminal (prototipo Main): cabecera, «Nueva venta» (abrir caja o formulario) y, a un lado, las
 * últimas ventas del turno. El resumen de caja, la actividad de la isla y la entrega de caja son de la parte 3c.
 */
export function Venta() {
  const { estado } = useSesion();

  if (estado.tipo === 'cargando') return <p role="status" aria-busy="true" className="t-cargando">Cargando…</p>;
  if (estado.tipo === 'sin-conexion') return <SesionSinConexion />;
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
  const reinicio = useRef<(() => void) | null>(null);
  const envio = useEnvioDeVenta({ alRegistrar: () => reinicio.current?.() });
  // La confirmación de «no se registró» es de una venta concreta (su uuid): no reaparece sola en la siguiente.
  const [confirmandoUuid, setConfirmandoUuid] = useState<string | null>(null);
  // Una venta pudo quedar sin resolver antes de recargar: se avisa hasta que el operador lo cierre.
  const [avisoDeRecarga, setAvisoDeRecarga] = useState(tomarAvisoDeRecarga);
  const cajaId = panel.data?.caja?.id;

  // Avisos en vivo (sección 5 de la spec): se vuelve a pedir lo que cambió; los datos del evento no se usan.
  // Un precio nuevo además sube la versión del precio: la cotización de antes ya no vale y no se puede vender con ella.
  const [versionDePrecio, setVersionDePrecio] = useState(0);
  useEnVivo({
    precio: [CLAVE_PANEL],
    bloqueo: [CLAVE_PANEL],
    caja: [CLAVE_PANEL, ['terminal', 'ventas']],
  });
  useAlRecibir(['precio'], () => setVersionDePrecio((v) => v + 1));
  const avisoDePrecio = useAvisoDePrecio(panel.data?.combustibles);
  const ventas = useVentasDeCaja(cajaId);

  const estado = envio.estado;
  const sinResolver = estado.tipo === 'enviando' || estado.tipo === 'por-confirmar' || estado.tipo === 'sin-confirmar';
  const uuidSinResolver = sinResolver ? estado.uuid : undefined;

  // Cerrar o recargar la pestaña con una venta sin resolver pide confirmación: el uuid solo vive en memoria.
  useEffect(() => {
    if (!sinResolver) return;
    const alCerrar = (evento: BeforeUnloadEvent) => {
      evento.preventDefault();
      evento.returnValue = '';
    };
    window.addEventListener('beforeunload', alCerrar);
    return () => window.removeEventListener('beforeunload', alCerrar);
  }, [sinResolver]);

  // Cada vez que la venta sigue sin resolverse se vuelve a mirar la lista: si la API la registró y solo se perdió la respuesta, aparece.
  const refrescarVentas = ventas.refetch;
  const pasoSinResolver = estado.tipo === 'por-confirmar' ? `p${estado.intento}` : estado.tipo === 'sin-confirmar' ? 's' : '';
  useEffect(() => {
    if (pasoSinResolver !== '' && cajaId !== undefined) void refrescarVentas();
  }, [pasoSinResolver, cajaId, refrescarVentas]);

  // Si la lista del turno ya trae la venta (mismo uuid), estaba registrada: se resuelve sola, sin pedir nada al operador.
  const resolverComoRegistrada = envio.resolverComoRegistrada;
  const hallada = uuidSinResolver === undefined ? undefined : ventas.data?.find((v) => v.uuid === uuidSinResolver);
  useEffect(() => {
    if (hallada !== undefined) resolverComoRegistrada(hallada);
  }, [hallada, resolverComoRegistrada]);

  // «Salir» solo termina si la API confirmó: sin conexión o con un 5xx el operador sigue dentro y reintenta (backend 4.14),
  // si no, su cuenta quedaría ocupada hasta que venza.
  const [errorDeSalida, setErrorDeSalida] = useState(false);
  const [saliendo, setSaliendo] = useState(false);
  const [cerrandoTurno, setCerrandoTurno] = useState(false);
  const [entregando, setEntregando] = useState(false);
  // Si la caja desaparece (el administrador la cerró, o ya no existe), el diálogo de entrega no queda «armado» para la siguiente.
  const hayCaja = panel.data?.caja != null;
  useEffect(() => {
    if (!hayCaja) setEntregando(false);
  }, [hayCaja]);
  // Lo último que se entregó, para el aviso «Caja #N entregada» mientras no haya otra caja abierta.
  const [entregada, setEntregada] = useState<{ cajaId: number; efectivoDeclarado: string } | null>(null);
  const alSalir = () => {
    if (saliendo) return;
    setSaliendo(true);
    setErrorDeSalida(false);
    salir(undefined, { exigirServidor: true })
      .then(() => navegar('/', { replace: true }))
      .catch(() => setErrorDeSalida(true))
      .finally(() => setSaliendo(false));
  };

  function cerrarAvisoDeRecarga() {
    setAvisoDeRecarga(false);
    // La marca del aviso es aparte de la de la venta en curso: cerrar el aviso no toca a otra venta.
    olvidarAvisoDeRecarga();
  }

  function pedirConfirmacion() {
    setConfirmandoUuid(uuidSinResolver ?? null);
    void ventas.refetch();
  }

  // Solo con datos: un refresco fallido no reemplaza la pantalla (la venta por confirmar sigue a la vista).
  if (panel.data === undefined) {
    if (panel.isPending) return <p role="status" aria-busy="true" className="t-cargando">Cargando…</p>;
    return (
      <div className="t-reintento t-cargando">
        <p role="alert" className="t-error">No se pudo cargar la terminal; inténtalo de nuevo.</p>
        <Boton onClick={() => void panel.refetch()}>Reintentar</Boton>
        {errorDeSalida && <p role="alert" className="t-error">No se pudo salir; revisa la conexión y reintenta</p>}
        <Boton onClick={alSalir} disabled={saliendo}>{errorDeSalida ? 'Reintentar salir' : 'Salir'}</Boton>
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
        {...(caja != null && { onEntregarCaja: () => setEntregando(true) })}
        onCerrarTurno={() => setCerrandoTurno(true)}
        saliendo={saliendo}
        {...(errorDeSalida && { errorDeSalida: 'No se pudo salir; revisa la conexión y reintenta' })}
        {...(sinResolver && { accionesBloqueadasPor: 'Hay una venta sin resolver: resuélvela antes de salir, entregar la caja o cerrar el turno' })}
      />
      <CerrarTurno
        abierto={cerrandoTurno}
        onCerrar={() => setCerrandoTurno(false)}
        {...(caja != null && {
          cajaAbierta: caja.id ?? 0,
          onEntregarCaja: () => {
            setCerrandoTurno(false);
            setEntregando(true);
          },
        })}
      />
      {caja != null && <EntregarCaja abierto={entregando} onCerrar={() => setEntregando(false)} caja={caja} onEntregada={setEntregada} />}
      <div className="t-venta__cuerpo">
        <main className="t-venta__principal">
          <div className="t-venta__titulo">
            <h1>Nueva venta</h1>
            {caja != null && <span className="t-venta__caja">Caja #{caja.id} · abierta a las {formatoHora(caja.abiertoEn)}</span>}
          </div>
          {avisoDeRecarga && (
            <div role="status" className="t-banner t-banner--ambar">
              <p>Una venta quedó por confirmar al recargar. Revisa “Últimas ventas del turno” antes de cobrar de nuevo.</p>
              <Boton onClick={cerrarAvisoDeRecarga}>Entendido</Boton>
            </div>
          )}
          {/* La región viva está siempre en la página y solo cambia su texto; el botón va fuera para que no se anuncie. */}
          <div className="t-aviso-precio-caja" {...(avisoDePrecio.aviso !== '' && { role: 'group', 'aria-label': 'Cambio de precio' })}>
            <p role="status" aria-live="polite" className="t-aviso-precio">{avisoDePrecio.aviso}</p>
            {avisoDePrecio.aviso !== '' && <Boton onClick={avisoDePrecio.cerrar}>Entendido</Boton>}
          </div>
          <p role="status" aria-live="polite" className="t-resultado">
            {caja == null && entregada !== null && `Caja #${entregada.cajaId} entregada · declaraste ${formatoSoles(entregada.efectivoDeclarado)}`}
          </p>
          {bloqueada && <p role="alert" className="t-error">Estación bloqueada: {datos.bloqueoMotivo ?? 'sin motivo indicado'}</p>}
          {caja == null ? (
            <AbrirCaja bloqueada={bloqueada} />
          ) : (
            <FormularioDeVenta combustibles={datos.combustibles ?? []} bloqueada={bloqueada} versionDePrecio={versionDePrecio} envio={envio} reinicio={reinicio} onRevisada={pedirConfirmacion} />
          )}
        </main>
        <aside className="t-venta__lateral" aria-label="Turno">
          <ActividadDeLaIsla surtidores={datos.surtidores ?? []} />
          {caja != null && (
            <>
              <UltimasVentas consulta={ventas} envio={envio.estado} />
              <ResumenDeCaja caja={caja} />
            </>
          )}
        </aside>
      </div>
      <Dialogo
        abierto={estado.tipo === 'sin-confirmar' && confirmandoUuid === estado.uuid}
        titulo="¿Seguro que no se registró?"
        onCerrar={() => setConfirmandoUuid(null)}
      >
        {ventas.isFetching ? (
          <p role="status">Consultando las últimas ventas del turno…</p>
        ) : ventas.isError ? (
          <p role="alert" className="t-error">No se pudieron consultar las últimas ventas; sin revisarlas no se puede descartar la venta.</p>
        ) : (
          <>
            <p>
              Ya se revisó “Últimas ventas del turno” y esta venta no aparece. Si confirmas y en realidad sí se registró, podrías cobrar dos
              veces: el cliente pagaría de nuevo. Confirma solo si estás seguro de que no se cobró.
            </p>
            <div className="t-dialogo__acciones">
              <Boton onClick={() => setConfirmandoUuid(null)}>Cancelar</Boton>
              <Boton
                variante="peligro"
                onClick={() => {
                  setConfirmandoUuid(null);
                  envio.descartar();
                }}
              >
                Sí, no se registró
              </Boton>
            </div>
          </>
        )}
      </Dialogo>
    </div>
  );
}
