import type { BloqueDeRespuesta, RespuestaAsistente, SugerenciaDelAsistente } from '@grifo/compartido/api';
import { Boton } from '@grifo/compartido/ui';
import type { MouseEvent, ReactNode, RefObject } from 'react';
import { Link, useNavigate } from 'react-router';
import { PetroIA } from '../../componentes/petroia/PetroIA';
import { esListaDeGuias, GuiaAbierta, ListaDeGuias } from './Guias';

export type Mensaje =
  | { id: number; tipo: 'persona'; texto: string; hora: string }
  | {
      id: number;
      tipo: 'asistente';
      texto: string;
      pie: string;
      hora: string;
      bloques?: ReadonlyArray<BloqueDeRespuesta>;
      resumen?: string | null;
      /** Lo escribió el asistente por iniciativa propia: no responde a ninguna pregunta. */
      aviso?: boolean;
      /** Con qué pregunta se sigue la conversación desde un aviso. */
      seguir?: { texto: string; pregunta: string };
      /** La sección del panel donde se atiende lo avisado, o de la que trata una guía. */
      destino?: { texto: string; a: string };
      /** Preguntas a un toque que propone la respuesta (otras guías del tutorial). */
      sugerencias?: ReadonlyArray<SugerenciaDelAsistente>;
      /** La respuesta es una guía del tutorial: su clave. Con ella se pinta como guía (icono, pasos en línea de tiempo). */
      guia?: string;
      /** El nombre de la sección del `destino` tal como lo envía el asistente (`cajas`): dice de qué área del menú es. */
      seccion?: string;
    }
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
  terminales: 'terminales',
  comparar_sedes: 'comparación de sedes',
  envios_sunat: 'envíos a SUNAT',
  cajas: 'cajas',
};

/** Con qué pregunta se pide el detalle de un aviso, según la consulta que dejó en su contexto. */
export function seguirDesdeAviso(contexto: RespuestaAsistente['contexto']): { texto: string; pregunta: string } | undefined {
  switch (contexto?.herramienta) {
    case 'cajas':
      return { texto: 'Ver los cierres del mes', pregunta: '¿Qué cajas no cuadraron este mes?' };
    case 'asistencia':
      return contexto.trabajador ? { texto: 'Ver su asistencia del mes', pregunta: `Asistencia de ${contexto.trabajador} este mes` } : undefined;
    case 'merma':
      return { texto: 'Ver la merma de la semana', pregunta: '¿Cómo va la merma de esta semana?' };
    case 'precios':
      return { texto: 'Ver los precios', pregunta: '¿Cómo van los precios?' };
    case 'envios_sunat':
      return { texto: 'Ver los envíos a SUNAT', pregunta: '¿Cómo van los envíos a SUNAT?' };
    default:
      return undefined;
  }
}

/** Las secciones a las que puede llevar un aviso (el `destino` que envía el asistente), con su nombre del menú. */
const SECCIONES_DE_UN_AVISO: Record<string, { a: string; nombre: string }> = {
  cajas: { a: '/cajas', nombre: 'Turnos y cajas' },
  comprobantes: { a: '/comprobantes', nombre: 'Comprobantes' },
  tanques: { a: '/tanques', nombre: 'Tanques' },
  combustibles: { a: '/combustibles', nombre: 'Combustibles' },
  estaciones: { a: '/estaciones', nombre: 'Estaciones' },
  solicitudes: { a: '/solicitudes', nombre: 'Solicitudes de ingreso' },
  personal: { a: '/personal', nombre: 'Personal' },
  programacion: { a: '/programacion', nombre: 'Programación' },
  terminales: { a: '/terminales', nombre: 'Terminales' },
  reportes: { a: '/reportes', nombre: 'Reportes' },
};

/** A dónde lleva un aviso. Una sección que este panel no conoce (un asistente más nuevo) no pinta enlace. */
export function destinoDeAviso(destino: RespuestaAsistente['destino']): { texto: string; a: string } | undefined {
  const seccion = destino === undefined ? undefined : SECCIONES_DE_UN_AVISO[destino];
  return seccion === undefined ? undefined : { texto: `Ir a ${seccion.nombre}`, a: seccion.a };
}

/** Cómo se llama en el menú una sección del panel («Turnos y cajas»), o `undefined` si este panel no la conoce. */
export function nombreDeSeccion(seccion: string | undefined): string | undefined {
  return seccion === undefined ? undefined : SECCIONES_DE_UN_AVISO[seccion]?.nombre;
}

/** Debajo de cada respuesta: quién la redactó y qué consulta usó (fuera de alcance no nombra ninguna). */
export function pieDeRespuesta(respuesta: Pick<RespuestaAsistente, 'origen' | 'herramienta' | 'aviso'>): string {
  if (respuesta.aviso === true) {
    return respuesta.origen === 'modelo' ? 'Redactado por la IA con cifras verificadas · tú decides qué hacer' : 'Armado con los datos del sistema · tú decides qué hacer';
  }
  if (respuesta.herramienta === 'tutorial') return 'Guía de uso del panel';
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
  /** Envía la pregunta con la que se pide el detalle de un aviso. */
  alSeguir?: (pregunta: string) => void;
  /** Con el chat vacío, al administrador se le presenta PetroIA y se le ofrecen las guías del panel (backend 4.31). */
  conGuias?: boolean;
  /** Hay una pregunta en curso: al final de la conversación asoma PetroIA con tres puntos que avanzan como una oruga. */
  pensando?: boolean;
};

const PASO = /^(\d+)\.\s+/;

/**
 * Los renglones de un grupo. Si vienen numerados en orden desde el 1 («1. …», «2. …», como los pasos de una guía),
 * van como lista numerada y el número lo pone la lista: si no, saldría la viñeta y además el número.
 */
function Renglones({ renglones }: { renglones: ReadonlyArray<string> }) {
  const sonPasos = renglones.length > 0 && renglones.every((renglon, k) => PASO.exec(renglon)?.[1] === String(k + 1));
  if (sonPasos) {
    return (
      <ol className="asistente-grupo__renglones asistente-grupo__renglones--pasos">
        {renglones.map((renglon, k) => (
          <li key={k}>{renglon.replace(PASO, '')}</li>
        ))}
      </ol>
    );
  }
  return (
    <ul className="asistente-grupo__renglones">
      {renglones.map((renglon, k) => (
        <li key={k}>{renglon}</li>
      ))}
    </ul>
  );
}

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
              <Renglones renglones={grupo.renglones} />
            </div>
          ))}
          {bloque.nota !== null && <p className="asistente-bloque__nota">{bloque.nota}</p>}
        </div>
      ))}
    </div>
  );
}

type MensajeDelAsistente = Extract<Mensaje, { tipo: 'asistente' }>;

/** Una guía del tutorial con sus pasos: un solo bloque con renglones y la clave de la guía. */
function esGuiaAbierta(m: MensajeDelAsistente): m is MensajeDelAsistente & { guia: string; bloques: ReadonlyArray<BloqueDeRespuesta> } {
  return m.guia !== undefined && m.bloques != null && m.bloques.length === 1 && m.bloques[0]!.grupos.some((g) => g.renglones.length > 0);
}

/** La lista de mensajes: `role="log"` (región educada) para que cada respuesta nueva se anuncie sola. */
export function Conversacion({ mensajes, alReintentar, deshabilitado, fin, antes, alSeguir, conGuias = false, pensando = false }: ConversacionProps) {
  const navegar = useNavigate();
  /**
   * Tocar un aviso en cualquier parte lleva a su sección, igual que su enlace «Ir a …» (que es lo que usa el teclado).
   * Un botón o un enlace de dentro hace lo suyo, y quien está seleccionando el texto para copiarlo no sale del chat.
   */
  function alTocarAviso(evento: MouseEvent<HTMLDivElement>, a: string) {
    if (evento.target instanceof Element && evento.target.closest('a, button') !== null) return;
    if ((window.getSelection()?.toString() ?? '') !== '') return;
    void navegar(a);
  }
  return (
    <div role="log" tabIndex={0} aria-label="Conversación con el asistente" className="asistente-mensajes">
      {antes}
      {mensajes.length === 0 &&
        (conGuias && alSeguir !== undefined ? (
          <div className="asistente-vacio">
            <p>Hola, soy PetroIA. Te respondo con los datos del grifo y también te guío paso a paso en las tareas del panel.</p>
            <Boton disabled={deshabilitado} onClick={() => alSeguir('¿Qué guías tienes?')}>
              Ver las guías de uso
            </Boton>
            <p>O elige una sugerencia, o escribe tu pregunta.</p>
          </div>
        ) : (
          <p className="asistente-vacio">¿Qué quieres consultar? Elige una sugerencia o escribe tu pregunta.</p>
        ))}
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
          <div
            key={m.id}
            className={`asistente-burbuja asistente-burbuja--ia${m.aviso === true ? ' asistente-burbuja--aviso' : ''}`}
            onClick={m.aviso === true && m.destino !== undefined ? (evento) => alTocarAviso(evento, m.destino!.a) : undefined}
          >
            {m.aviso === true && <p className="asistente-burbuja__marca">Aviso del asistente</p>}
            {esGuiaAbierta(m) ? (
              <GuiaAbierta guia={m.guia} bloque={m.bloques[0]!} destino={m.destino} nombreDeLaSeccion={nombreDeSeccion(m.seccion)} seccion={m.seccion}>
                {alSeguir !== undefined &&
                  m.sugerencias?.map((s) => (
                    <Boton key={s.texto} disabled={deshabilitado} onClick={() => alSeguir(s.pregunta)}>
                      {s.texto}
                    </Boton>
                  ))}
              </GuiaAbierta>
            ) : m.bloques != null && m.bloques.length > 0 ? (
              <Estructura bloques={m.bloques} resumen={m.resumen ?? null} />
            ) : (
              <p className="asistente-burbuja__texto">{m.texto}</p>
            )}
            {!esGuiaAbierta(m) && esListaDeGuias(m.sugerencias) && alSeguir !== undefined && (
              <ListaDeGuias guias={m.sugerencias} nombreDeSeccion={nombreDeSeccion} deshabilitado={deshabilitado} alElegir={alSeguir} />
            )}
            {!esGuiaAbierta(m) && !esListaDeGuias(m.sugerencias) && (((m.seguir !== undefined || m.sugerencias !== undefined) && alSeguir !== undefined) || m.destino !== undefined) && (
              <div className="asistente-burbuja__seguir">
                {m.destino !== undefined && (
                  <Link className="g-boton g-boton--secundario" to={m.destino.a}>
                    {m.destino.texto}
                  </Link>
                )}
                {m.seguir !== undefined && alSeguir !== undefined && (
                  <Boton disabled={deshabilitado} onClick={() => alSeguir(m.seguir!.pregunta)}>
                    {m.seguir.texto}
                  </Boton>
                )}
                {alSeguir !== undefined &&
                  m.sugerencias?.map((s) => (
                    <Boton key={s.texto} disabled={deshabilitado} onClick={() => alSeguir(s.pregunta)}>
                      {s.texto}
                    </Boton>
                  ))}
              </div>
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
      {pensando && (
        // Decorativo: quien usa lector de pantalla oye «Pensando…» en la región de estado, bajo la conversación.
        <div className="asistente-pensando" aria-hidden="true">
          <span className="asistente-pensando__cara">
            <PetroIA gesto="pensando" tamano={30} encuadre="gota" />
          </span>
          <span className="asistente-oruga">
            <i />
            <i />
            <i />
          </span>
        </div>
      )}
      <div ref={fin} />
    </div>
  );
}
