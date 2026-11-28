import { crearFetchConSesion } from './cliente';
import type { FuenteDeToken, OpcionesCliente } from './cliente';
import { exigir } from './errores';

/**
 * Respuesta de `POST /api/v1/asistente/preguntar`. El servicio `ia/` (FastAPI) no está en el OpenAPI de
 * Spring, así que el tipo se declara a mano según `ia/asistente/app.py`.
 */
export type RespuestaAsistente = {
  respuesta: string;
  /** `modelo`: redactada por la IA con cifras verificadas; `plantilla`: armada en código con los datos. */
  origen: 'modelo' | 'plantilla';
  /** Nombre de la consulta usada (`ventas`, `tanques`, …) o `fuera_de_alcance`. */
  herramienta: string;
  verificada: boolean;
  generadoEn: string;
  /** Lo que se eligió en este turno, sin cifras: se guarda con la pregunta y se reenvía en `historial`. */
  contexto?: ContextoDeTurno;
  /**
   * La misma respuesta con estructura, armada en código con los datos: es lo que se pinta. Un asistente sin
   * actualizar no la envía; entonces se pinta `respuesta`.
   */
  bloques?: ReadonlyArray<BloqueDeRespuesta>;
  /** La frase que redactó la IA (con cifras verificadas), si redactó; va sobre los bloques. */
  resumen?: string | null;
};

/** Un título, sus renglones (sueltos o en grupos con subtítulo) y una nota al pie. */
export type BloqueDeRespuesta = {
  titulo: string;
  grupos: ReadonlyArray<{ titulo: string | null; renglones: ReadonlyArray<string> }>;
  nota: string | null;
};

/** La consulta elegida y sus parámetros. No lleva cifras ni el texto de la respuesta. */
export type ContextoDeTurno = {
  herramienta: string;
  periodo: string | null;
  fecha: string | null;
  trabajador: string | null;
  elemento: string | null;
  comprobante: string | null;
  sede: string | null;
};

/** Un turno anterior de la conversación: la pregunta y el contexto de su respuesta. */
export type TurnoAnterior = { pregunta: string } & Partial<ContextoDeTurno>;

/** Cuántos turnos anteriores se reenvían; el asistente tampoco mira más. */
export const TURNOS_DE_MEMORIA = 4;

/**
 * El asistente de IA. Usa el mismo `fetch` con sesión que el cliente tipado (cabecera de navegador,
 * token y renovación ante un 401). Los errores del servicio llegan como `{ detail }`, que `exigir`
 * convierte en `ErrorDeApi`; sin respuesta (red caída) el `fetch` lanza `TypeError`.
 */
export function crearAsistente(sesion: FuenteDeToken, opciones: OpcionesCliente = {}) {
  const enviar = crearFetchConSesion(sesion, opciones);
  const base = opciones.base ?? '';
  return {
    /**
     * `historial` son los turnos anteriores de esta conversación: el asistente los usa solo para entender una
     * pregunta de seguimiento («¿y ayer?»), nunca para redactar. Vacío o ausente, el cuerpo es solo la pregunta.
     */
    async preguntar(pregunta: string, señal?: AbortSignal, historial: ReadonlyArray<TurnoAnterior> = []): Promise<RespuestaAsistente> {
      const peticion = new Request(`${base}/api/v1/asistente/preguntar`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify(historial.length > 0 ? { pregunta, historial: historial.slice(-TURNOS_DE_MEMORIA) } : { pregunta }),
        ...(señal !== undefined && { signal: señal }),
      });
      const response = await enviar(peticion);
      const cuerpo: unknown = await response.json().catch(() => undefined);
      return exigir<RespuestaAsistente>(response.ok ? { data: cuerpo as RespuestaAsistente, response } : { error: cuerpo, response });
    },
  };
}
