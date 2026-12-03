import { useEffect, useId, useRef, useState } from 'react';
import { useLocation } from 'react-router';
import { useAvisosDelAsistente } from '../../consultas/useAvisosDelAsistente';
import { ChatAbierto } from '../../secciones/asistente/ChatAbierto';
import type { Mensaje } from '../../secciones/asistente/Conversacion';
import { useChat } from '../../secciones/asistente/useChat';
import { PetroIA } from './PetroIA';
import { useNovedades } from './useNovedades';
import './petroia.css';

/** Lo que el globito se queda a la vista antes de guardarse. */
const GLOBITO_MS = 6_000;
/** En la página del asistente el chat ya está abierto: la burbuja no se dibuja. */
const RUTA_DEL_ASISTENTE = '/asistente';

const nombreDelBoton = (sinLeer: number) =>
  sinLeer <= 0 ? 'Abrir PetroIA' : `Abrir PetroIA, ${sinLeer} ${sinLeer === 1 ? 'mensaje sin leer' : 'mensajes sin leer'}`;

/**
 * PetroIA como burbuja flotante, al estilo Messenger, en todas las pantallas del panel salvo la del asistente: abajo a
 * la derecha, encima del contenido y debajo de los diálogos (que van en la capa superior). Cuando llega algo que no
 * hizo quien mira asoma un globito con el texto por 6 s; el número rojo es el `sinLeer` del servidor (el mismo del
 * menú). Al hacer clic despliega el chat (`ChatAbierto`), que se cierra con Escape, con su botón o con un clic fuera.
 * La revisión de novedades (`useNovedades`) sigue también en la página del asistente.
 */
export function Burbuja() {
  useNovedades();
  const { gesto, ultimoNuevo, nuevos } = useChat();
  const sinLeer = useAvisosDelAsistente().data?.sinLeer ?? 0;
  const { pathname } = useLocation();
  // Abierto en la ruta donde se abrió: al pasar a otra pantalla (o a la del asistente) se cierra del todo, y al regresar
  // no se vuelve a abrir solo (abierto, el chat marca todo como leído).
  const [abiertoEn, setAbiertoEn] = useState<string | null>(null);
  if (abiertoEn !== null && abiertoEn !== pathname) setAbiertoEn(null);
  const abierto = abiertoEn === pathname;
  // El último globito que ya se guardó: no vuelve a asomar hasta que llegue otro mensaje.
  const [guardado, setGuardado] = useState<Mensaje | null>(null);
  const boton = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  const contador = useRef<HTMLSpanElement>(null);
  const idTitulo = useId();
  const idPanel = useId();
  const enAsistente = pathname === RUTA_DEL_ASISTENTE;
  const globito = !abierto && !enAsistente && ultimoNuevo !== null && ultimoNuevo !== guardado ? ultimoNuevo : null;

  useEffect(() => {
    if (globito === null) return;
    // Con un globito ya a la vista la clase `--llego` sigue puesta: el rebote y el «pop» se reinician para este mensaje.
    // Sin animaciones (movimiento reducido, o un navegador sin la API) no hay nada que reiniciar.
    for (const elemento of [boton.current, contador.current]) {
      elemento?.getAnimations?.().forEach((animacion) => {
        animacion.cancel();
        animacion.play();
      });
    }
    const temporizador = setTimeout(() => setGuardado(globito), GLOBITO_MS);
    return () => clearTimeout(temporizador);
  }, [globito]);

  function cerrar() {
    setAbiertoEn(null);
    boton.current?.focus();
  }

  /** Con un clic fuera el foco va a lo que se tocó; si eso no lo toma (un título, el fondo), vuelve a la burbuja. */
  function cerrarPorClicFuera() {
    setAbiertoEn(null);
    setTimeout(() => {
      if (document.activeElement === null || document.activeElement === document.body) boton.current?.focus();
    });
  }

  // Al abrir, el foco entra al campo de la pregunta.
  useEffect(() => {
    if (abierto) panel.current?.querySelector('textarea')?.focus();
  }, [abierto]);

  // En el móvil el chat ocupa toda la pantalla (petroia.css). Al salir el teclado, la parte visible se achica y puede
  // desplazarse: el chat toma ese alto y esa posición, para que el campo de la pregunta nunca quede bajo el teclado.
  useEffect(() => {
    const visible = window.visualViewport;
    const chat = panel.current;
    if (!abierto || visible == null || chat === null) return;
    const ajustar = () => {
      chat.style.setProperty('--petroia-alto', `${visible.height}px`);
      chat.style.setProperty('--petroia-arriba', `${visible.offsetTop}px`);
    };
    ajustar();
    visible.addEventListener('resize', ajustar);
    visible.addEventListener('scroll', ajustar);
    return () => {
      visible.removeEventListener('resize', ajustar);
      visible.removeEventListener('scroll', ajustar);
    };
  }, [abierto]);

  // Escape y un clic fuera lo cierran. El Escape de un diálogo de dentro («Borrar historial») es de ese diálogo.
  useEffect(() => {
    if (!abierto) return;
    const alTeclear = (evento: KeyboardEvent) => {
      if (evento.key !== 'Escape' || evento.defaultPrevented) return;
      if (evento.target instanceof Element && evento.target.closest('dialog') !== null) return;
      cerrar();
    };
    const alPulsar = (evento: PointerEvent) => {
      const donde = evento.target;
      if (!(donde instanceof Node) || panel.current?.contains(donde) || boton.current?.contains(donde)) return;
      cerrarPorClicFuera();
    };
    document.addEventListener('keydown', alTeclear);
    document.addEventListener('pointerdown', alPulsar);
    return () => {
      document.removeEventListener('keydown', alTeclear);
      document.removeEventListener('pointerdown', alPulsar);
    };
  }, [abierto]);

  // Después de los hooks: en la página del asistente la revisión sigue, pero no se dibuja nada.
  if (enAsistente) return null;

  return (
    <div className={`petroia-burbuja${globito !== null ? ' petroia-burbuja--llego' : ''}`}>
      {abierto && (
        <div ref={panel} id={idPanel} role="dialog" aria-labelledby={idTitulo} className="g-tarjeta asistente-chat petroia-panel">
          <ChatAbierto
            titulo={
              <h2 id={idTitulo} className="petroia-panel__titulo">
                PetroIA
              </h2>
            }
            cerrar={
              <button type="button" className="petroia-panel__cerrar" aria-label="Cerrar PetroIA" onClick={cerrar}>
                ✕
              </button>
            }
          />
        </div>
      )}
      {/* Siempre en la página, vacía si no hay nada que decir: así se anuncia lo que aparece, sin tomar el foco. */}
      <div role="status" aria-live="polite" aria-label="PetroIA dice" className="petroia-globito">
        {globito !== null && globito.tipo === 'asistente' && (
          // Un nodo por mensaje: su animación de 6 s empieza de cero aunque el anterior siga a la vista.
          <div key={globito.id} className="petroia-globito__burbuja">
            <p className={`petroia-globito__quien${gesto === 'alerta' ? ' petroia-globito__quien--alerta' : ''}`}>{`PetroIA · ${globito.hora}`}</p>
            <p className="petroia-globito__texto">{globito.texto}</p>
            {nuevos > 1 && (
              <p className="petroia-globito__mas">
                {`+${nuevos - 1}`}
                <span className="g-solo-lector">{nuevos - 1 === 1 ? ' mensaje más' : ' mensajes más'}</span>
              </p>
            )}
          </div>
        )}
      </div>
      <button
        ref={boton}
        type="button"
        className="petroia-burbuja__boton"
        aria-label={nombreDelBoton(sinLeer)}
        aria-expanded={abierto}
        aria-controls={abierto ? idPanel : undefined}
        onClick={() => (abierto ? cerrar() : setAbiertoEn(pathname))}
      >
        <PetroIA gesto={gesto} tamano={48} encuadre="gota" />
      </button>
      {sinLeer > 0 && (
        <span ref={contador} className="petroia-burbuja__contador" aria-hidden="true">
          {sinLeer}
        </span>
      )}
    </div>
  );
}
