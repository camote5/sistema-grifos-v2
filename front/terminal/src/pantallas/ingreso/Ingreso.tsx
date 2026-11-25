import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo } from '@grifo/compartido/ui';
import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { Navigate } from 'react-router';
import { DatosDelEquipo } from '../../componentes/DatosDelEquipo';
import { TecladoNumerico } from '../../componentes/TecladoNumerico';
import { iniciales } from '../../componentes/nombres';
import { SesionSinConexion } from '../../componentes/SesionSinConexion';
import { useAvisoDeNavegacion } from '../../componentes/useAvisoDeNavegacion';
import { useEnLinea } from '../../componentes/useEnLinea';
import { CLAVE_EQUIPO, useEquipo } from '../../consultas/useEquipo';
import { useOperadores } from '../../consultas/useOperadores';
import type { Operador } from '../../consultas/useOperadores';

const MAXIMO = 6;
const MINIMO = 4;

/**
 * Ingreso del operador (prototipo TerminalPin): a la izquierda los datos del equipo; a la derecha «¿Quién
 * atiende?», su PIN y el teclado. Una cuenta con usuario y contraseña también puede entrar. Un ingreso que
 * espera aprobación pasa a `/espera`; uno aprobado, a `/venta`. El PIN se borra al cambiar de operador y tras
 * cada intento.
 */
export function Ingreso() {
  const { estado, iniciarConPin, iniciar } = useSesion();
  const [avisoDeNavegacion, ocultarAviso] = useAvisoDeNavegacion();
  const enLinea = useEnLinea();
  const [avisoOculto, setAvisoOculto] = useState(false);
  const consultas = useQueryClient();
  const equipo = useEquipo();
  const operadores = useOperadores(equipo.isSuccess);
  const [elegido, setElegido] = useState<Operador | null>(null);
  const [pin, setPin] = useState('');
  const [conClave, setConClave] = useState(false);
  const [enviando, setEnviando] = useState(false);
  // Objeto nuevo en cada fallo: así el mensaje se anuncia de nuevo aunque el texto se repita.
  const [error, setError] = useState<{ texto: string } | null>(null);

  const escribir = useCallback((digito: string) => setPin((actual) => (actual.length >= MAXIMO ? actual : actual + digito)), []);
  const borrarUno = useCallback(() => setPin((actual) => actual.slice(0, -1)), []);
  const borrarTodo = useCallback(() => setPin(''), []);

  // Una consulta de operadores rechazada con 403 puede ser un equipo desvinculado: se vuelve a preguntar por él
  // (una vez por error, no en cada render).
  const errorDeOperadores = operadores.error;
  useEffect(() => {
    if (errorDeOperadores instanceof ErrorDeApi && errorDeOperadores.estado === 403) {
      void consultas.invalidateQueries({ queryKey: CLAVE_EQUIPO });
    }
  }, [errorDeOperadores, consultas]);

  if (estado.tipo === 'sin-conexion') return <SesionSinConexion />;
  if (estado.tipo === 'activa') return <Navigate to="/venta" replace />;
  if (estado.tipo === 'pendiente') return <Navigate to="/espera" replace />;
  // Sin credencial de equipo (400) hay que activarlo; desvinculado o desactivado (403), también, y se explica por qué.
  if (equipo.error instanceof ErrorDeApi && (equipo.error.estado === 400 || equipo.error.estado === 403)) {
    return <Navigate to="/activar" replace state={equipo.error.estado === 403 ? { aviso: equipo.error.detalle } : undefined} />;
  }

  const aviso = avisoOculto ? undefined : ((estado.tipo === 'anonima' ? estado.aviso : undefined) ?? avisoDeNavegacion);

  /** Un fallo muestra el mensaje de la API; un 403 puede ser que el equipo ya no sea una terminal activa: se vuelve a preguntar. */
  function alFallar(causa: unknown) {
    setError({ texto: causa instanceof ErrorDeApi ? causa.detalle : 'No se pudo conectar; inténtalo de nuevo' });
    if (causa instanceof ErrorDeApi && causa.estado === 403) void consultas.invalidateQueries({ queryKey: CLAVE_EQUIPO });
  }

  async function ingresarConPin() {
    if (elegido?.usuarioId === undefined || pin.length < MINIMO || enviando) return;
    setEnviando(true);
    setError(null);
    try {
      await iniciarConPin(elegido.usuarioId, pin);
    } catch (causa) {
      alFallar(causa);
    } finally {
      // El PIN no se reutiliza: se borra tras cada intento.
      setPin('');
      setEnviando(false);
    }
  }

  async function ingresarConClave(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    const formulario = evento.currentTarget;
    const datos = new FormData(formulario);
    setEnviando(true);
    setError(null);
    try {
      await iniciar(String(datos.get('usuario') ?? ''), String(datos.get('clave') ?? ''), { desdeTerminal: true });
    } catch (causa) {
      alFallar(causa);
      formulario.reset();
    } finally {
      setEnviando(false);
    }
  }

  function elegir(operador: Operador) {
    setElegido(operador);
    setPin('');
    setError(null);
    // El aviso de un ingreso anterior ya cumplió: se oculta al empezar con otro operador.
    setAvisoOculto(true);
    ocultarAviso();
  }

  // Antes de ingresar no hay aviso en vivo (sin token no hay ticket): se informa si hay red y si el equipo respondió.
  const conexion = !enLinea || equipo.isRefetchError ? 'Sin conexión' : 'En línea';

  return (
    <div className="t-ingreso">
      <aside className="t-equipo">
        <div className="t-equipo__marca">
          <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M4 21V5a2 2 0 0 1 2-2h7a2 2 0 0 1 2 2v16" />
            <path d="M3 21h13" />
            <path d="M6 8h7" />
            <path d="M15 9l3 2v6a1.5 1.5 0 0 0 3 0V8l-3-3" />
          </svg>
          <strong>GRIFO</strong>
        </div>
        {equipo.isSuccess ? (
          <DatosDelEquipo equipo={equipo.data} conexion={conexion} />
        ) : (
          <h1 className="t-equipo__titulo">GRIFO</h1>
        )}
        <p className="t-equipo__nota">
          Tu ingreso lo aprueba el administrador desde el panel. La credencial del equipo vive en una cookie protegida: si el equipo
          se desvincula, esta pantalla deja de funcionar al instante.
        </p>
      </aside>

      <main className="t-ingreso__principal">
        {aviso !== undefined && error === null && <p role="status" className="t-aviso">{aviso}</p>}
        {error !== null && <p role="alert" className="t-error">{error.texto}</p>}

        {equipo.isPending && (equipo.fetchStatus === 'paused' || !enLinea) ? (
          // Sin red la consulta espera (TanStack la pausa) o reintenta sola: se dice, no se queda «Cargando…».
          <p role="status">Sin conexión; revisa la red. Esta pantalla sigue sola cuando vuelva.</p>
        ) : equipo.isPending || estado.tipo === 'cargando' ? (
          <p role="status" aria-busy="true">Cargando…</p>
        ) : equipo.isError ? (
          <div className="t-reintento">
            <p role="alert" className="t-error">
              {enLinea ? 'No se pudo conectar con el servidor; inténtalo de nuevo.' : 'Sin conexión; revisa la red y reintenta.'}
            </p>
            <Boton onClick={() => void equipo.refetch()}>Reintentar</Boton>
          </div>
        ) : conClave ? (
          <form className="g-tarjeta t-clave" aria-label="Entrar con usuario y contraseña" onSubmit={(e) => void ingresarConClave(e)}>
            <h2 className="t-seccion__titulo">Entrar con usuario y contraseña</h2>
            <fieldset disabled={enviando} className="t-clave__campos">
              <Campo etiqueta="Usuario">
                <input name="usuario" type="text" autoComplete="username" autoCapitalize="none" autoCorrect="off" spellCheck={false} required />
              </Campo>
              <Campo etiqueta="Contraseña">
                <input name="clave" type="password" autoComplete="current-password" required />
              </Campo>
              <Boton type="submit" variante="primario" className="t-boton-grande">
                Ingresar
              </Boton>
            </fieldset>
            <Boton onClick={() => setConClave(false)}>Volver al PIN</Boton>
          </form>
        ) : (
          <>
            <section aria-labelledby="quien" className="t-seccion">
              <h2 id="quien" className="t-seccion__titulo">¿Quién atiende?</h2>
              {operadores.isPending ? (
                <p role="status" aria-busy="true">Cargando operadores…</p>
              ) : operadores.isError ? (
                <p role="alert" className="t-error">No se pudo cargar la lista de operadores; entra con usuario y contraseña o inténtalo de nuevo.</p>
              ) : operadores.data.length === 0 ? (
                <p>Ningún operador tiene PIN todavía; pide al administrador que lo asigne.</p>
              ) : (
                <div className="t-operadores" role="group" aria-labelledby="quien" tabIndex={0}>
                  {operadores.data.map((operador) => {
                    const esElegido = operador.usuarioId === elegido?.usuarioId;
                    return (
                      <button
                        key={operador.usuarioId}
                        type="button"
                        className="t-operador"
                        aria-pressed={esElegido}
                        onClick={(evento) => {
                          elegir(operador);
                          // La lista se desplaza por dentro: el operador elegido no se pierde de vista.
                          evento.currentTarget.scrollIntoView?.({ block: 'nearest' });
                        }}
                      >
                        <span className="t-operador__avatar" aria-hidden="true">{iniciales(operador.nombre ?? '')}</span>
                        <span className="t-operador__nombre">{operador.nombre}</span>
                      </button>
                    );
                  })}
                </div>
              )}
            </section>

            <section aria-labelledby="pin" className="t-pin">
              <div className="t-pin__datos">
                <h2 id="pin" className="t-seccion__titulo">{elegido ? `PIN de ${elegido.nombre}` : 'Elige quién atiende para escribir el PIN'}</h2>
                <div className="t-pin__puntos" aria-hidden="true">
                  {Array.from({ length: MAXIMO }, (_, i) => (
                    <span key={i} className={i < pin.length ? 't-punto t-punto--lleno' : i < MINIMO ? 't-punto' : 't-punto t-punto--opcional'} />
                  ))}
                </div>
                <p role="status" className="g-solo-lector">{pin.length} de {MAXIMO} dígitos escritos</p>
                <p className="t-pin__ayuda">De 4 a 6 dígitos.</p>
                <Boton
                  variante="primario"
                  className="t-boton-grande"
                  disabled={elegido === null || pin.length < MINIMO || enviando}
                  onClick={() => void ingresarConPin()}
                >
                  Ingresar
                </Boton>
                <Boton className="t-enlace" onClick={() => setConClave(true)}>
                  Entrar con usuario y contraseña
                </Boton>
              </div>
              <TecladoNumerico
                activo={elegido !== null && !enviando}
                onDigito={escribir}
                onBorrarUno={borrarUno}
                onBorrarTodo={borrarTodo}
                onConfirmar={() => void ingresarConPin()}
              />
            </section>
          </>
        )}
      </main>
    </div>
  );
}
