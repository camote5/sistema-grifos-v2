import { ErrorDeApi, TURNOS_DE_MEMORIA } from '@grifo/compartido/api';
import type { TurnoAnterior } from '@grifo/compartido/api';
import { Boton, Pastilla } from '@grifo/compartido/ui';
import { useSesion } from '@grifo/compartido/sesion';
import { useEffect, useRef, useState } from 'react';
import type { KeyboardEvent, SyntheticEvent } from 'react';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { horaDeLima } from '../../componentes/texto';
import { usePreguntar } from '../../consultas/usePreguntar';
import { Conversacion, pieDeRespuesta } from './Conversacion';
import type { Mensaje } from './Conversacion';
import { Sugerencias } from './Sugerencias';
import './asistente.css';

const LIMITE = 500;
const NO_DISPONIBLE = 'El asistente no está disponible en este momento. Intenta en unos minutos.';

const ahora = () => horaDeLima(new Date().toISOString());
// Por el nombre, no por `instanceof DOMException`: el `fetch` y la ventana pueden ser de contextos distintos.
const esCancelacion = (error: unknown) => error instanceof Error && error.name === 'AbortError';

const SIN_DATOS = ['conversacion', 'fuera_de_alcance'];

/**
 * Chat con el asistente de IA. La conversación vive solo en la memoria de esta sección: se pierde al
 * recargar o salir (puede traer datos del personal; no va a ningún almacenamiento del navegador).
 */
export function Asistente() {
  const { estado } = useSesion();
  const rol = estado.tipo === 'activa' ? estado.usuario.rol : undefined;
  const { preguntar, pendiente, cancelar } = usePreguntar();
  const [mensajes, setMensajes] = useState<Mensaje[]>([]);
  const [texto, setTexto] = useState('');
  const [aviso, setAviso] = useState('');
  // Guarda contra el doble envío en el mismo instante (antes de que React pinte `pendiente`).
  const enviando = useRef(false);
  const siguienteId = useRef(1);
  // Los últimos turnos (pregunta + lo que el asistente eligió), para que entienda un «¿y ayer?». Solo en memoria.
  const turnos = useRef<TurnoAnterior[]>([]);
  const fin = useRef<HTMLDivElement>(null);

  useEffect(() => {
    fin.current?.scrollIntoView?.({ block: 'end' });
  }, [mensajes, pendiente]);

  /** Envía una pregunta; con `reintentoDe` repite la ya mostrada en vez de agregarla otra vez. */
  function enviar(pregunta: string, reintentoDe?: number) {
    const limpia = pregunta.trim();
    if (enviando.current || limpia.length < 2) return;
    enviando.current = true;
    const id = reintentoDe ?? siguienteId.current++;
    setAviso('');
    if (reintentoDe === undefined) setMensajes((previos) => [...previos, { id, tipo: 'persona', texto: limpia, hora: ahora() }]);
    preguntar({ pregunta: limpia, historial: turnos.current }, {
      onSuccess: (respuesta) => {
        // Solo las consultas con datos: un saludo o un «eso no lo respondo» no ayudan a entender la siguiente pregunta.
        if (respuesta.contexto !== undefined && !SIN_DATOS.includes(respuesta.contexto.herramienta)) {
          turnos.current = [...turnos.current, { pregunta: limpia, ...respuesta.contexto }].slice(-TURNOS_DE_MEMORIA);
        }
        setMensajes((previos) => [
          ...previos,
          {
            id: siguienteId.current++,
            tipo: 'asistente',
            texto: respuesta.respuesta,
            pie: pieDeRespuesta(respuesta),
            hora: ahora(),
            ...(respuesta.bloques !== undefined && { bloques: respuesta.bloques, resumen: respuesta.resumen ?? null }),
          },
        ]);
      },
      onError: (error) => {
        if (esCancelacion(error)) {
          // Se quita la pregunta de la lista y vuelve al campo para reenviarla.
          setMensajes((previos) => previos.filter((m) => m.id !== id));
          // Solo si el campo sigue vacío: no pisa lo que se haya escrito mientras tanto.
          setTexto((actual) => (actual === '' ? limpia : actual));
          setAviso('Consulta cancelada. Tu pregunta sigue escrita.');
          return;
        }
        // Sin respuesta (red) o con un 5xx el asistente no está disponible; un 4xx dice su `detail`.
        const noDisponible = !(error instanceof ErrorDeApi) || error.estado >= 500;
        setMensajes((previos) => [
          ...previos,
          {
            id: siguienteId.current++,
            tipo: 'error',
            texto: noDisponible ? NO_DISPONIBLE : error.detalle,
            hora: ahora(),
            ...(noDisponible && { reintentoDe: id }),
          },
        ]);
      },
      onSettled: () => {
        enviando.current = false;
      },
    });
  }

  function nuevaConversacion() {
    turnos.current = [];
    setMensajes([]);
  }

  function alReintentar(error: Extract<Mensaje, { tipo: 'error' }>) {
    const pregunta = mensajes.find((m) => m.id === error.reintentoDe);
    if (pregunta?.tipo !== 'persona') return;
    setMensajes((previos) => previos.filter((m) => m.id !== error.id));
    enviar(pregunta.texto, pregunta.id);
  }

  function alEnviar(evento: SyntheticEvent) {
    evento.preventDefault();
    const pregunta = texto;
    enviar(pregunta);
    if (pregunta.trim().length >= 2) setTexto('');
  }

  // Enter envía; Mayús+Enter agrega una línea.
  function alTeclear(evento: KeyboardEvent<HTMLTextAreaElement>) {
    if (evento.key === 'Enter' && !evento.shiftKey && !evento.nativeEvent.isComposing) {
      evento.preventDefault();
      evento.currentTarget.form?.requestSubmit();
    }
  }

  return (
    <div className="asistente">
      <CabeceraDePagina
        titulo="Asistente"
        subtitulo="Pregunta por ventas, tanques, merma y, si eres administrador, por el personal. Solo consulta: no cambia nada, y cada cifra sale de los datos del sistema."
      >
        <Pastilla tono="verde">Solo consulta</Pastilla>
      </CabeceraDePagina>
      <section aria-label="Chat con el asistente" className="g-tarjeta asistente-chat">
        <div className="asistente-chat__cabecera">
          <strong>Asistente</strong>
          <Boton disabled={pendiente || mensajes.length === 0} onClick={nuevaConversacion}>
            Nueva conversación
          </Boton>
        </div>
        <Conversacion mensajes={mensajes} alReintentar={alReintentar} deshabilitado={pendiente} fin={fin} />
        {/* Siempre en la página: así se anuncia lo que aparece dentro (guía de accesibilidad de MWG). */}
        <div role="status" aria-live="polite" className="asistente-estado">
          {pendiente ? (
            <>
              <span>Pensando…</span>
              <Boton onClick={cancelar}>Cancelar</Boton>
            </>
          ) : (
            aviso
          )}
        </div>
        <Sugerencias rol={rol} deshabilitadas={pendiente} alElegir={(pregunta) => enviar(pregunta)} />
        <form className="asistente-redactor" onSubmit={alEnviar}>
          <label className="g-campo__etiqueta asistente-redactor__etiqueta">
            <span>Tu pregunta</span>
            <textarea
              rows={2}
              maxLength={LIMITE}
              value={texto}
              placeholder="¿Cuánto se vendió ayer?"
              onChange={(e) => setTexto(e.target.value)}
              onKeyDown={alTeclear}
            />
          </label>
          <div className="asistente-redactor__pie">
            <span className="asistente-redactor__ayuda">La primera respuesta puede tardar unos segundos.</span>
            <span className="asistente-redactor__contador">{`${texto.length}/${LIMITE}`}</span>
            <Boton type="submit" variante="primario" disabled={pendiente || texto.trim().length < 2}>
              Enviar
            </Boton>
          </div>
        </form>
      </section>
    </div>
  );
}
