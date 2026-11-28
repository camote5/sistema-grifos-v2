import type { BloqueDeRespuesta, RespuestaAsistente } from '@grifo/compartido/api';
import { Boton } from '@grifo/compartido/ui';
import type { ReactNode, RefObject } from 'react';

export type Mensaje =
  | { id: number; tipo: 'persona'; texto: string; hora: string }
  | { id: number; tipo: 'asistente'; texto: string; pie: string; hora: string; bloques?: ReadonlyArray<BloqueDeRespuesta>; resumen?: string | null }
  | { id: number; tipo: 'error'; texto: string; hora: string; reintentoDe?: number }
  /** Donde empezó una conversación nueva: lo anterior sigue a la vista, pero ya no cuenta para un «¿y ayer?». */
  | { id: number; tipo: 'separador' };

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
  /** Lo que va sobre el primer mensaje: el botón para traer turnos más viejos del historial. */
  antes?: ReactNode;
};

/**
 * Una respuesta con estructura: el resumen de la IA (si redactó) y, por bloque, su título, sus renglones como lista
 * (con subtítulo si van en grupo) y su nota. Todo el texto viene armado del asistente: aquí solo se pinta.
 */
function Estructura({ bloques, resumen }: { bloques: ReadonlyArray<BloqueDeRespuesta>; resumen: string | null }) {
  return (
    <div className="asistente-estructura">
      {resumen !== null && resumen !== '' && <p className="asistente-estructura__resumen">{resumen}</p>}
      {bloques.map((bloque, i) => (
        <div key={i} className="asistente-bloque">
          {/* Un bloque de solo texto (un saludo, un aviso) no es un título: va como texto normal. */}
          <p className={bloque.grupos.length > 0 || bloque.nota !== null ? 'asistente-bloque__titulo' : 'asistente-burbuja__texto'}>{bloque.titulo}</p>
          {bloque.grupos.map((grupo, j) => (
            <div key={j} className="asistente-grupo">
              {grupo.titulo !== null && <p className="asistente-grupo__titulo">{grupo.titulo}</p>}
              <ul className="asistente-grupo__renglones">
                {grupo.renglones.map((renglon, k) => (
                  <li key={k}>{renglon}</li>
                ))}
              </ul>
            </div>
          ))}
          {bloque.nota !== null && <p className="asistente-bloque__nota">{bloque.nota}</p>}
        </div>
      ))}
    </div>
  );
}

/** La lista de mensajes: `role="log"` (región educada) para que cada respuesta nueva se anuncie sola. */
export function Conversacion({ mensajes, alReintentar, deshabilitado, fin, antes }: ConversacionProps) {
  return (
    <div role="log" tabIndex={0} aria-label="Conversación con el asistente" className="asistente-mensajes">
      {antes}
      {mensajes.length === 0 && <p className="asistente-vacio">¿Qué quieres consultar? Elige una sugerencia o escribe tu pregunta.</p>}
      {mensajes.map((m) =>
        m.tipo === 'persona' ? (
          <div key={m.id} className="asistente-burbuja asistente-burbuja--propia">
            <p className="asistente-burbuja__texto">{m.texto}</p>
            <p className="asistente-burbuja__pie">{m.hora}</p>
          </div>
        ) : m.tipo === 'separador' ? (
          <p key={m.id} className="asistente-separador">
            Nueva conversación
          </p>
        ) : m.tipo === 'asistente' ? (
          <div key={m.id} className="asistente-burbuja asistente-burbuja--ia">
            {m.bloques != null && m.bloques.length > 0 ? (
              <Estructura bloques={m.bloques} resumen={m.resumen ?? null} />
            ) : (
              <p className="asistente-burbuja__texto">{m.texto}</p>
            )}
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
