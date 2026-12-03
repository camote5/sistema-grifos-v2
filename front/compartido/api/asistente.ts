import { crearFetchConSesion } from './cliente';
import type { FuenteDeToken, OpcionesCliente } from './cliente';
import { ErrorDeApi, exigir } from './errores';

/**
 * Respuesta de `POST /api/v1/asistente/preguntar`. El servicio `ia/` (FastAPI) no está en el OpenAPI de
 * Spring, así que el tipo se declara a mano según `ia/asistente/app.py`.
 */
/**
 * Una pregunta a un toque. Si es una guía del tutorial trae además su clave, la sección del panel a la que lleva y
 * cuántos pasos tiene: el panel la pinta como tarjeta.
 */
export type SugerenciaDelAsistente = { texto: string; pregunta: string; guia?: string; destino?: string; pasos?: number };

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
  /** El asistente lo escribió por iniciativa propia (backend 4.28): el turno no tiene pregunta. */
  aviso?: boolean;
  /** El gesto de PetroIA para este mensaje (backend 4.28). Un mensaje guardado sin él se lee como `tranquilo`. */
  gesto?: 'tranquilo' | 'alerta' | 'contento';
  /** El tipo de la novedad (4.29), cuando el mensaje es una novedad. */
  novedad?: string;
  /** Quien mira hizo la acción: no cuenta como no leído ni cambia el gesto. */
  propio?: boolean;
  /** La sección del panel donde se atiende lo avisado o de la que trata una guía (`cajas`, `tanques`, …). Es un nombre, no una ruta. */
  destino?: string;
  /** Preguntas a un toque que propone esta respuesta (las guías del tutorial, backend 4.31; con qué seguir, 4.32). */
  sugerencias?: ReadonlyArray<SugerenciaDelAsistente>;
  /** La respuesta es una guía del tutorial (4.31): su clave (`cerrar_caja`…). Una respuesta guardada antes no la trae. */
  guia?: string;
  /** Solo en la respuesta en dos tiempos (4.32): son los datos ya consultados; la redacción llega después. */
  parcial?: boolean;
};

/** Una línea de la respuesta en dos tiempos: los datos, la respuesta completa o un fallo a medio camino. */
type LineaEnDosTiempos = (RespuestaAsistente & { etapa: 'datos' | 'final' }) | { etapa: 'error'; detail?: string };

/** Lo que devuelve la revisión de avisos: los que el asistente acaba de escribir y cuántos hay sin leer. */
export type RevisionDeAvisos = { nuevos: ReadonlyArray<TurnoGuardado>; sinLeer: number };

/**
 * Algo que sigue sin resolver (backend 4.28, «Pendientes»): una fila de la lista fija sobre el chat. El asistente lo
 * calcula del estado real cada vez; no se marca como leído ni se descarta.
 */
export type PendienteDelAsistente = {
  /** Estable mientras el problema siga: sirve de `key`. */
  clave: string;
  /** 1 SUNAT, 2 estación bloqueada, 3 tanque sin stock, 4 solicitudes que esperan, 5 cajas abiertas de días anteriores. */
  prioridad: number;
  tipo: string;
  /** Corto, para una línea de la lista. */
  titulo: string;
  /** Una frase con el detalle. */
  detalle: string;
  /** La sección del panel donde se atiende (`cajas`, `comprobantes`, …). Es un nombre, no una ruta. */
  destino: string | null;
  /** Desde cuándo (ISO con desfase), si se sabe. */
  desde: string | null;
  cuenta: number;
  /** Solo en el centro: de qué sede es. */
  sede?: string | null;
  sedeNombre?: string | null;
};

/** Lo que responde `GET /api/v1/asistente/pendientes`: ya ordenados por prioridad y, dentro de ella, del más antiguo al más nuevo. */
export type PendientesDelAsistente = { pendientes: ReadonlyArray<PendienteDelAsistente>; total: number };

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

/** Un turno guardado en el historial del asistente (en su máquina): la pregunta y la respuesta tal como se entregó. */
export type TurnoGuardado = {
  id: number;
  /** Cuándo se respondió (ISO con desfase). */
  cuando: string;
  pregunta: string;
  /** Empezó una conversación: los turnos anteriores no cuentan para entender una pregunta de seguimiento. */
  inicio: boolean;
  respuesta: RespuestaAsistente;
};

/** Una página del historial, del turno más viejo al más nuevo. `hayMas`: quedan turnos anteriores. */
export type PaginaDeHistorial = { turnos: ReadonlyArray<TurnoGuardado>; hayMas: boolean };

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
    async preguntar(
      pregunta: string,
      señal?: AbortSignal,
      historial: ReadonlyArray<TurnoAnterior> = [],
      /** La primera pregunta tras «Nueva conversación»: queda marcada así en el historial guardado. */
      nueva = false,
    ): Promise<RespuestaAsistente> {
      const peticion = new Request(`${base}/api/v1/asistente/preguntar`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({
          pregunta,
          ...(historial.length > 0 && { historial: historial.slice(-TURNOS_DE_MEMORIA) }),
          ...(nueva && { nueva: true }),
        }),
        ...(señal !== undefined && { signal: señal }),
      });
      const response = await enviar(peticion);
      const cuerpo: unknown = await response.json().catch(() => undefined);
      return exigir<RespuestaAsistente>(response.ok ? { data: cuerpo as RespuestaAsistente, response } : { error: cuerpo, response });
    },
    /**
     * La misma pregunta, en dos tiempos (backend 4.32): `alTenerDatos` recibe los datos ya consultados en cuanto están,
     * y la promesa se cumple con la respuesta completa (la misma de `preguntar`). Si no hay nada que redactar llega solo
     * la completa. Un asistente sin actualizar no tiene esta ruta (404 o 405): entonces se pregunta como siempre.
     */
    async preguntarEnDosTiempos(
      pregunta: string,
      alTenerDatos: (parcial: RespuestaAsistente) => void,
      señal?: AbortSignal,
      historial: ReadonlyArray<TurnoAnterior> = [],
      nueva = false,
    ): Promise<RespuestaAsistente> {
      const pedir = (ruta: string, acepta: string) =>
        enviar(
          new Request(`${base}/api/v1/asistente/${ruta}`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', Accept: acepta },
            body: JSON.stringify({
              pregunta,
              ...(historial.length > 0 && { historial: historial.slice(-TURNOS_DE_MEMORIA) }),
              ...(nueva && { nueva: true }),
            }),
            ...(señal !== undefined && { signal: señal }),
          }),
        );
      let response = await pedir('preguntar/progresivo', 'application/x-ndjson, application/json');
      const enDosTiempos = response.ok && response.body !== null && (response.headers.get('Content-Type') ?? '').includes('ndjson');
      if (response.status === 404 || response.status === 405) response = await pedir('preguntar', 'application/json');
      if (!enDosTiempos) {
        const cuerpo: unknown = await response.json().catch(() => undefined);
        return exigir<RespuestaAsistente>(response.ok ? { data: cuerpo as RespuestaAsistente, response } : { error: cuerpo, response });
      }
      const lector = response.body!.getReader();
      const decodificador = new TextDecoder();
      let resto = '';
      for (;;) {
        const { done, value } = await lector.read();
        resto += decodificador.decode(value, { stream: !done });
        const lineas = resto.split('\n');
        resto = done ? '' : (lineas.pop() ?? '');
        for (const texto of lineas) {
          if (texto.trim() === '') continue;
          const linea = JSON.parse(texto) as LineaEnDosTiempos;
          if (linea.etapa === 'final') return linea;
          if (linea.etapa === 'error') throw new ErrorDeApi(502, 'El asistente no terminó la respuesta', linea.detail ?? 'El asistente no terminó la respuesta');
          alTenerDatos(linea);
        }
        if (done) throw new ErrorDeApi(502, 'El asistente no terminó la respuesta', 'El asistente no terminó la respuesta');
      }
    },
    /** El historial guardado de quien tiene la sesión; `antes` (el `id` del turno más viejo ya cargado) pide la página anterior. */
    async historial(antes?: number): Promise<PaginaDeHistorial> {
      const consulta = antes === undefined ? '' : `?antes=${antes}`;
      const response = await enviar(new Request(`${base}/api/v1/asistente/historial${consulta}`, { headers: { Accept: 'application/json' } }));
      const cuerpo: unknown = await response.json().catch(() => undefined);
      return exigir<PaginaDeHistorial>(response.ok ? { data: cuerpo as PaginaDeHistorial, response } : { error: cuerpo, response });
    },
    /**
     * Pide al asistente que revise si hay algo que avisar (backend 4.28). Lo hace con la sesión de quien mira y, como
     * mucho, cada pocas horas: llamarlo seguido no cuesta nada.
     */
    async revisarAvisos(): Promise<RevisionDeAvisos> {
      const response = await enviar(new Request(`${base}/api/v1/asistente/avisos/revisar`, { method: 'POST', headers: { Accept: 'application/json' } }));
      const cuerpo: unknown = await response.json().catch(() => undefined);
      return exigir<RevisionDeAvisos>(response.ok ? { data: cuerpo as RevisionDeAvisos, response } : { error: cuerpo, response });
    },
    /** Escribe en el chat las novedades (4.29) que aún no vio quien mira y entrega `{nuevos, sinLeer}`, como `revisarAvisos`. */
    async revisarNovedades(): Promise<RevisionDeAvisos> {
      const response = await enviar(new Request(`${base}/api/v1/asistente/novedades/revisar`, { method: 'POST', headers: { Accept: 'application/json' } }));
      const cuerpo: unknown = await response.json().catch(() => undefined);
      return exigir<RevisionDeAvisos>(response.ok ? { data: cuerpo as RevisionDeAvisos, response } : { error: cuerpo, response });
    },
    /** Lo que sigue sin resolver, por prioridad (backend 4.28, «Pendientes»). Solo lee: se puede pedir cuantas veces haga falta. */
    async pendientes(señal?: AbortSignal): Promise<PendientesDelAsistente> {
      const response = await enviar(
        new Request(`${base}/api/v1/asistente/pendientes`, { headers: { Accept: 'application/json' }, ...(señal !== undefined && { signal: señal }) }),
      );
      const cuerpo: unknown = await response.json().catch(() => undefined);
      return exigir<PendientesDelAsistente>(response.ok ? { data: cuerpo as PendientesDelAsistente, response } : { error: cuerpo, response });
    },
    /** Marca como leídos todos los avisos de quien tiene la sesión. */
    async marcarAvisosLeidos(): Promise<void> {
      const response = await enviar(new Request(`${base}/api/v1/asistente/avisos/leidos`, { method: 'POST', headers: { Accept: 'application/json' } }));
      const cuerpo: unknown = await response.json().catch(() => undefined);
      exigir<unknown>(response.ok ? { data: cuerpo ?? {}, response } : { error: cuerpo, response });
    },
    /** Borra el historial guardado de quien tiene la sesión. */
    async borrarHistorial(): Promise<void> {
      const response = await enviar(new Request(`${base}/api/v1/asistente/historial`, { method: 'DELETE', headers: { Accept: 'application/json' } }));
      const cuerpo: unknown = await response.json().catch(() => undefined);
      exigir<unknown>(response.ok ? { data: cuerpo ?? {}, response } : { error: cuerpo, response });
    },
  };
}
