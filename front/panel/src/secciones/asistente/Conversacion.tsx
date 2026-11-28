import type { RespuestaAsistente } from '@grifo/compartido/api';
import { Boton } from '@grifo/compartido/ui';
import type { RefObject } from 'react';

export type Mensaje =
  | { id: number; tipo: 'persona'; texto: string; hora: string }
  | { id: number; tipo: 'asistente'; texto: string; pie: string; hora: string }
  | { id: number; tipo: 'error'; texto: string; hora: string; reintentoDe?: number };

/** Nombres de las consultas del asistente (las de `ia/asistente/herramientas.py`), como en Django. */
const CONSULTAS_DEL_ASISTENTE: Record<string, string> = {
  asistencia: 'asistencia',
  horario: 'horario',
  anomalias: 'anomalías',
  ventas: 'ventas',
  tanques: 'tanques',
  merma: 'merma',
  ventas_operador: 'ventas del operador',
  sesiones_operador: 'sesiones del operador',
  envios_sunat: 'envíos a SUNAT',
};

/** Debajo de cada respuesta: quién la redactó y qué consulta usó (fuera de alcance no nombra ninguna). */
export function pieDeRespuesta(respuesta: Pick<RespuestaAsistente, 'origen' | 'herramienta'>): string {
  // Un saludo o una charla no consulta nada: no hay cifras que verificar.
  if (respuesta.herramienta === 'conversacion') return 'Conversación · sin datos del sistema';
  const origen = respuesta.origen === 'modelo' ? 'Redactado por la IA con cifras verificadas' : 'Respuesta armada con los datos del sistema';
  const consulta = CONSULTAS_DEL_ASISTENTE[respuesta.herramienta];
  return consulta === undefined ? origen : `${origen} · consulta ${consulta}`;
}

type ConversacionProps = {
  mensajes: ReadonlyArray<Mensaje>;
  /** Repite la pregunta de un error «no disponible» (sin duplicar la pregunta en la lista). */
  alReintentar: (mensaje: Extract<Mensaje, { tipo: 'error' }>) => void;
  deshabilitado: boolean;
  /** Último hijo del registro: al mostrarlo se desplaza el propio registro (el contenedor con scroll). */
  fin: RefObject<HTMLDivElement | null>;
};

/** La lista de mensajes: `role="log"` (región educada) para que cada respuesta nueva se anuncie sola. */
export function Conversacion({ mensajes, alReintentar, deshabilitado, fin }: ConversacionProps) {
  return (
    <div role="log" tabIndex={0} aria-label="Conversación con el asistente" className="asistente-mensajes">
      {mensajes.length === 0 && <p className="asistente-vacio">¿Qué quieres consultar? Elige una sugerencia o escribe tu pregunta.</p>}
      {mensajes.map((m) =>
        m.tipo === 'persona' ? (
          <div key={m.id} className="asistente-burbuja asistente-burbuja--propia">
            <p className="asistente-burbuja__texto">{m.texto}</p>
            <p className="asistente-burbuja__pie">{m.hora}</p>
          </div>
        ) : m.tipo === 'asistente' ? (
          <div key={m.id} className="asistente-burbuja asistente-burbuja--ia">
            <p className="asistente-burbuja__texto">{m.texto}</p>
            <p className="asistente-burbuja__pie">
              <span>{m.pie}</span>
              <span>{m.hora}</span>
            </p>
          </div>
        ) : (
          <div key={m.id} className="asistente-burbuja asistente-burbuja--error">
            <p className="asistente-burbuja__texto">{m.texto}</p>
            <p className="asistente-burbuja__pie">
              {m.reintentoDe !== undefined && (
                <Boton variante="peligro" disabled={deshabilitado} onClick={() => alReintentar(m)}>
                  Reintentar
                </Boton>
              )}
              <span>{m.hora}</span>
            </p>
          </div>
        ),
      )}
      <div ref={fin} />
    </div>
  );
}
