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
};

/**
 * El asistente de IA. Usa el mismo `fetch` con sesión que el cliente tipado (cabecera de navegador,
 * token y renovación ante un 401). Los errores del servicio llegan como `{ detail }`, que `exigir`
 * convierte en `ErrorDeApi`; sin respuesta (red caída) el `fetch` lanza `TypeError`.
 */
export function crearAsistente(sesion: FuenteDeToken, opciones: OpcionesCliente = {}) {
  const enviar = crearFetchConSesion(sesion, opciones);
  const base = opciones.base ?? '';
  return {
    async preguntar(pregunta: string, señal?: AbortSignal): Promise<RespuestaAsistente> {
      const peticion = new Request(`${base}/api/v1/asistente/preguntar`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ pregunta }),
        ...(señal !== undefined && { signal: señal }),
      });
      const response = await enviar(peticion);
      const cuerpo: unknown = await response.json().catch(() => undefined);
      return exigir<RespuestaAsistente>(response.ok ? { data: cuerpo as RespuestaAsistente, response } : { error: cuerpo, response });
    },
  };
}
