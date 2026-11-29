import type { TurnoGuardado } from '@grifo/compartido/api';
import { createContext, useContext } from 'react';
import type { Mensaje } from './Conversacion';

/** El gesto de PetroIA: `pensando` mientras espera una respuesta; si no, el del mensaje sin leer más grave. */
export type Gesto = 'tranquilo' | 'alerta' | 'contento' | 'pensando';

/** La conversación con el asistente, una sola para todo el panel (la da `ChatProvider`, montado en el `Marco`). */
export type Chat = {
  mensajes: ReadonlyArray<Mensaje>;
  pendiente: boolean;
  /** Envía una pregunta (se ignora con menos de 2 letras o con otra en curso). */
  preguntar: (texto: string) => void;
  cancelar: () => void;
  /** Agrega al final los turnos que escribió el asistente (avisos, novedades); los ya pintados se saltan. */
  recibir: (turnos: ReadonlyArray<TurnoGuardado>) => void;
  /** Carga lo ya conversado la primera vez que se abre el chat; después no hace nada (si falló, reintenta). */
  cargarHistorial: () => void;
  verAnteriores: () => void;
  hayMas: boolean;
  cargandoAnteriores: boolean;
  /** Lo pone `verAnteriores` al anteponer turnos más viejos: la vista no baja al final esa vez (y lo vuelve a false). */
  sinBajar: { current: boolean };
  borrar: () => Promise<void>;
  nuevaConversacion: () => void;
  /** Repite la pregunta de un error «no disponible» sin duplicarla en la lista. */
  reintentar: (error: Extract<Mensaje, { tipo: 'error' }>) => void;
  /** Lo escrito en el campo: una pregunta cancelada vuelve aquí. */
  texto: string;
  setTexto: (texto: string) => void;
  /** Lo que anuncia la región de estado («Consulta cancelada…», «Historial borrado.»). */
  aviso: string;
  /** Todo leído: vacía lo no leído y `ultimoNuevo`, y lo marca en el asistente (`useMarcarAvisosLeidos`). Se llama al abrir el chat. */
  marcarLeidos: () => void;
  /** Cuántos mensajes sin leer hay, sin los propios. */
  nuevos: number;
  gesto: Gesto;
  /** El más grave (y, entre iguales, el más reciente) de los que acaban de llegar sin ser propios; o null. */
  ultimoNuevo: Mensaje | null;
};

export const ContextoDeChat = createContext<Chat | null>(null);

export function useChat(): Chat {
  const chat = useContext(ContextoDeChat);
  if (chat === null) throw new Error('useChat() se usó fuera de ChatProvider');
  return chat;
}
