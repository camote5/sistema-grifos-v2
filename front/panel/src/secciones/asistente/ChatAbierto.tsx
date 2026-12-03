import { Boton } from '@grifo/compartido/ui';
import { useSesion } from '@grifo/compartido/sesion';
import { focusManager } from '@tanstack/react-query';
import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import type { KeyboardEvent, ReactNode, SyntheticEvent } from 'react';
import { useLocation } from 'react-router';
import { DialogoDeConfirmacion } from '../../componentes/DialogoDeConfirmacion';
import { useAvisosDelAsistente } from '../../consultas/useAvisosDelAsistente';
import { Conversacion } from './Conversacion';
import { Pendientes } from './Pendientes';
import { Sugerencias } from './Sugerencias';
import { useChat } from './useChat';
import './asistente.css';

const LIMITE = 500;

type ChatAbiertoProps = {
  /** El título del chat: «PetroIA» en la página y en el panel de la burbuja. */
  titulo: ReactNode;
  /** El botón de cerrar, en el renglón del título y a la derecha (el «✕» de la burbuja); la página no lo lleva. */
  cerrar?: ReactNode;
};

/**
 * El chat abierto con PetroIA, el mismo en la página del asistente y en el panel de la burbuja: los pendientes (fijos
 * arriba, backend 4.28), la conversación, la
 * región de estado, las sugerencias y el campo de la pregunta, sobre la conversación de `ChatProvider` (en el `Marco`).
 * Al montarse carga lo ya conversado (solo la primera vez) y, mientras se ve, todo queda leído: lo que había al abrir y
 * lo que llegue. Nada va al almacenamiento del navegador.
 */
export function ChatAbierto({ titulo, cerrar }: ChatAbiertoProps) {
  const { estado } = useSesion();
  const rol = estado.tipo === 'activa' ? estado.usuario.rol : undefined;
  const ruta = useLocation().pathname;
  const chat = useChat();
  const { mensajes, pendiente, cancelar, texto, setTexto, aviso, hayMas, cargandoAnteriores, cargarHistorial, sinBajar, marcarLeidos, nuevos } = chat;
  const fin = useRef<HTMLDivElement>(null);
  const [confirmandoBorrado, setConfirmandoBorrado] = useState(false);
  const revision = useAvisosDelAsistente();
  const sinLeer = revision.data?.sinLeer ?? 0;
  // La primera vez se marca al abrir, haya o no algo sin leer, en cuanto se sabe qué trae la revisión de avisos.
  const marcada = useRef(false);
  // Si la pestaña se ve: el mismo criterio que el sondeo de TanStack Query.
  const visible = useSyncExternalStore(
    (avisar) => focusManager.subscribe(avisar),
    () => focusManager.isFocused(),
  );

  // Al volver a abrir el chat se baja al final aunque hayan llegado turnos más viejos mientras no se miraba.
  useEffect(() => {
    sinBajar.current = false;
  }, [sinBajar]);

  // Al traer turnos más viejos no se baja al final: se está leyendo hacia arriba.
  useEffect(() => {
    if (sinBajar.current) {
      sinBajar.current = false;
      return;
    }
    fin.current?.scrollIntoView?.({ block: 'end' });
  }, [mensajes, pendiente, sinBajar]);

  // Al abrir: lo ya conversado (solo la primera vez; después ya está en memoria).
  useEffect(() => {
    cargarHistorial();
    // Solo al montar: `cargarHistorial` no hace nada si ya se cargó.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Con el chat abierto todo queda leído: lo que había al abrir y lo que llegue mientras se mira. Con la pestaña oculta
  // nadie lo mira (y otra pestaña de la misma cuenta podría estar mirando): se marca al volver.
  useEffect(() => {
    if (revision.isPending || !visible) return;
    if (!marcada.current || nuevos > 0 || sinLeer > 0) {
      marcada.current = true;
      marcarLeidos();
    }
    // `marcarLeidos` cambia en cada render del proveedor: lo que dispara es lo que llega.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [revision.isPending, nuevos, sinLeer, visible]);

  const enviar = (pregunta: string) => chat.preguntar(pregunta);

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
    <>
      <div className="asistente-chat__cabecera">
        {titulo}
        {cerrar}
        <div className="asistente-chat__acciones">
          <Boton disabled={pendiente || mensajes.length === 0} onClick={chat.nuevaConversacion}>
            Nueva conversación
          </Boton>
          <Boton disabled={pendiente || mensajes.length === 0} onClick={() => setConfirmandoBorrado(true)}>
            Borrar historial
          </Boton>
        </div>
      </div>
      {/* Fuera del contenedor que se desplaza: la lista queda fija mientras se conversa. */}
      <Pendientes />
      <Conversacion
        mensajes={mensajes}
        alReintentar={chat.reintentar}
        deshabilitado={pendiente}
        fin={fin}
        alSeguir={(pregunta) => enviar(pregunta)}
        conGuias={rol === 'ADMIN'}
        pensando={pendiente}
        antes={
          hayMas && (
            <div className="asistente-anteriores">
              <Boton disabled={cargandoAnteriores} onClick={chat.verAnteriores}>
                Ver mensajes anteriores
              </Boton>
            </div>
          )
        }
      />
      <DialogoDeConfirmacion
        abierto={confirmandoBorrado}
        titulo="Borrar historial"
        confirmar="Sí, borrar"
        variante="peligro"
        onCerrar={() => setConfirmandoBorrado(false)}
        onConfirmar={chat.borrar}
      >
        <p>Se borran todas tus conversaciones con el asistente guardadas en esta sede. No se puede deshacer.</p>
      </DialogoDeConfirmacion>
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
      <Sugerencias rol={rol} ruta={ruta} deshabilitadas={pendiente} alElegir={(pregunta) => enviar(pregunta)} />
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
    </>
  );
}
