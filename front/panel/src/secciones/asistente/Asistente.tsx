import { ErrorDeApi, TURNOS_DE_MEMORIA } from '@grifo/compartido/api';
import type { RespuestaAsistente, TurnoAnterior, TurnoGuardado } from '@grifo/compartido/api';
import { Boton, Pastilla } from '@grifo/compartido/ui';
import { useSesion } from '@grifo/compartido/sesion';
import { useEffect, useRef, useState } from 'react';
import type { KeyboardEvent, SyntheticEvent } from 'react';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { DialogoDeConfirmacion } from '../../componentes/DialogoDeConfirmacion';
import { asistenteApi } from '../../consultas/cliente';
import { horaDeLima, hoyEnLima } from '../../componentes/texto';
import { useAvisosDelAsistente, useMarcarAvisosLeidos } from '../../consultas/useAvisosDelAsistente';
import { usePreguntar } from '../../consultas/usePreguntar';
import { Conversacion, pieDeRespuesta, seguirDesdeAviso } from './Conversacion';
import type { Mensaje } from './Conversacion';
import { Sugerencias } from './Sugerencias';
import './asistente.css';

const LIMITE = 500;
const NO_DISPONIBLE = 'El asistente no está disponible en este momento. Intenta en unos minutos.';

const ahora = () => horaDeLima(new Date().toISOString());
// Por el nombre, no por `instanceof DOMException`: el `fetch` y la ventana pueden ser de contextos distintos.
const esCancelacion = (error: unknown) => error instanceof Error && error.name === 'AbortError';

const SIN_DATOS = ['conversacion', 'fuera_de_alcance'];

/** La hora de un mensaje guardado: sola si es de hoy; con su día si es anterior. */
function horaDeGuardado(iso: string): string {
  const hora = horaDeLima(iso);
  const dia = iso.slice(0, 10);
  return dia === hoyEnLima() || dia.length < 10 ? hora : `${dia.slice(8, 10)}/${dia.slice(5, 7)} ${hora}`;
}

const conDatos = (respuesta: RespuestaAsistente) => respuesta.contexto != null && !SIN_DATOS.includes(respuesta.contexto.herramienta);

/**
 * Chat con el asistente de IA. La conversación la guarda el asistente en su máquina, por persona: al abrir la
 * sección se carga lo ya conversado y nada va al almacenamiento del navegador (puede traer datos del personal).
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
  // La siguiente pregunta empieza una conversación: se marca así en el historial guardado.
  const nueva = useRef(false);
  // El turno más viejo que ya se cargó del historial y si quedan anteriores.
  const [masViejo, setMasViejo] = useState<number | null>(null);
  const [hayMas, setHayMas] = useState(false);
  const [cargandoAnteriores, setCargandoAnteriores] = useState(false);
  const [confirmandoBorrado, setConfirmandoBorrado] = useState(false);
  // Al traer turnos más viejos no se baja al final: se está leyendo hacia arriba.
  const sinBajar = useRef(false);
  // Los turnos del historial que ya están en pantalla: un aviso llega por la revisión y también por el historial.
  const pintados = useRef(new Set<number>());
  const avisos = useAvisosDelAsistente().data;
  const marcarLeidos = useMarcarAvisosLeidos();

  useEffect(() => {
    if (sinBajar.current) {
      sinBajar.current = false;
      return;
    }
    fin.current?.scrollIntoView?.({ block: 'end' });
  }, [mensajes, pendiente]);

  /**
   * Los turnos guardados como mensajes: la pregunta, su respuesta y, donde empezó otra conversación, el corte. Un aviso
   * no tiene pregunta: lo escribió el asistente por iniciativa propia. Cada turno se pinta una sola vez (`pintados`).
   */
  function comoMensajes(guardados: ReadonlyArray<TurnoGuardado>, primeroDeTodos: boolean): Mensaje[] {
    return guardados.flatMap((turno, i) => {
      if (pintados.current.has(turno.id)) return [];
      pintados.current.add(turno.id);
      const hora = horaDeGuardado(turno.cuando);
      const r = turno.respuesta;
      const esAviso = r.aviso === true;
      const seguir = esAviso ? seguirDesdeAviso(r.contexto) : undefined;
      return [
        ...(turno.inicio && !(primeroDeTodos && i === 0) ? [{ id: siguienteId.current++, tipo: 'separador' as const }] : []),
        ...(esAviso ? [] : [{ id: siguienteId.current++, tipo: 'persona' as const, texto: turno.pregunta, hora }]),
        {
          id: siguienteId.current++,
          tipo: 'asistente' as const,
          texto: r.respuesta,
          pie: pieDeRespuesta(r),
          hora,
          ...(r.bloques != null && { bloques: r.bloques, resumen: r.resumen ?? null }),
          ...(esAviso && { aviso: true }),
          ...(seguir !== undefined && { seguir }),
        },
      ];
    });
  }

  /** Lo que el asistente recuerda de un turno guardado; de un aviso, su título hace de pregunta. */
  const comoTurnoAnterior = (t: TurnoGuardado): TurnoAnterior => ({
    pregunta: t.pregunta !== '' ? t.pregunta : (t.respuesta.bloques?.[0]?.titulo ?? 'Aviso del asistente'),
    ...t.respuesta.contexto,
  });

  // Al abrir: lo ya conversado. Si el historial no responde (o el asistente aún no lo tiene), se empieza en blanco.
  useEffect(() => {
    let vigente = true;
    asistenteApi()
      .historial()
      .then((pagina) => {
        if (!vigente || pagina.turnos.length === 0) return;
        const desde = pagina.turnos.map((t) => t.inicio).lastIndexOf(true);
        turnos.current = pagina.turnos
          .slice(Math.max(desde, 0))
          .filter((t) => conDatos(t.respuesta))
          .map(comoTurnoAnterior)
          .slice(-TURNOS_DE_MEMORIA);
        setMasViejo(pagina.turnos[0]!.id);
        setHayMas(pagina.hayMas);
        // Delante de lo que se haya preguntado mientras cargaba.
        setMensajes((previos) => [...comoMensajes(pagina.turnos, !pagina.hayMas), ...previos]);
      })
      .catch(() => undefined);
    return () => {
      vigente = false;
    };
    // Solo al montar: `comoMensajes` no depende de nada que cambie.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Con el chat abierto todo aviso queda leído: los que había y los que lleguen mientras se mira.
  useEffect(() => {
    if (avisos === undefined) return;
    if (avisos.nuevos.length > 0) {
      const nuevos = comoMensajes(avisos.nuevos, false);
      if (nuevos.length > 0) {
        turnos.current = [...turnos.current, ...avisos.nuevos.filter((t) => conDatos(t.respuesta)).map(comoTurnoAnterior)].slice(-TURNOS_DE_MEMORIA);
        setMensajes((previos) => [...previos, ...nuevos]);
      }
    }
    if (avisos.sinLeer > 0) marcarLeidos();
    // `comoMensajes` y `comoTurnoAnterior` no dependen de nada que cambie.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [avisos, marcarLeidos]);

  function verAnteriores() {
    if (masViejo === null || cargandoAnteriores) return;
    setCargandoAnteriores(true);
    asistenteApi()
      .historial(masViejo)
      .then((pagina) => {
        setHayMas(pagina.hayMas);
        if (pagina.turnos.length === 0) return;
        setMasViejo(pagina.turnos[0]!.id);
        sinBajar.current = true;
        setMensajes((previos) => [...comoMensajes(pagina.turnos, !pagina.hayMas), ...previos]);
      })
      .catch(() => setAviso('No se pudieron traer los mensajes anteriores. Intenta de nuevo.'))
      .finally(() => setCargandoAnteriores(false));
  }

  async function borrarHistorial() {
    try {
      await asistenteApi().borrarHistorial();
      turnos.current = [];
      nueva.current = false;
      pintados.current.clear();
      setMensajes([]);
      setMasViejo(null);
      setHayMas(false);
      setAviso('Historial borrado.');
    } catch {
      setAviso('No se pudo borrar el historial. Intenta de nuevo.');
    }
  }

  /** Envía una pregunta; con `reintentoDe` repite la ya mostrada en vez de agregarla otra vez. */
  function enviar(pregunta: string, reintentoDe?: number) {
    const limpia = pregunta.trim();
    if (enviando.current || limpia.length < 2) return;
    enviando.current = true;
    const id = reintentoDe ?? siguienteId.current++;
    setAviso('');
    if (reintentoDe === undefined) setMensajes((previos) => [...previos, { id, tipo: 'persona', texto: limpia, hora: ahora() }]);
    preguntar({ pregunta: limpia, historial: turnos.current, nueva: nueva.current }, {
      onSuccess: (respuesta) => {
        nueva.current = false;
        // Solo las consultas con datos: un saludo o un «eso no lo respondo» no ayudan a entender la siguiente pregunta.
        if (respuesta.contexto != null && conDatos(respuesta)) {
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
            ...(respuesta.bloques != null && { bloques: respuesta.bloques, resumen: respuesta.resumen ?? null }),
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

  /** Corta el hilo: la siguiente pregunta no hereda nada. Lo ya conversado sigue a la vista y en el historial. */
  function nuevaConversacion() {
    turnos.current = [];
    nueva.current = true;
    setMensajes((previos) => (previos.at(-1)?.tipo === 'separador' ? previos : [...previos, { id: siguienteId.current++, tipo: 'separador' }]));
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
        subtitulo="Pregunta por ventas, cajas, tanques, merma y, si eres administrador, por el personal. También te avisa por su cuenta cuando ve algo que conviene revisar. Solo consulta: no cambia nada, y cada cifra sale de los datos del sistema."
      >
        <Pastilla tono="verde">Solo consulta</Pastilla>
      </CabeceraDePagina>
      <section aria-label="Chat con el asistente" className="g-tarjeta asistente-chat">
        <div className="asistente-chat__cabecera">
          <strong>Asistente</strong>
          <div className="asistente-chat__acciones">
            <Boton disabled={pendiente || mensajes.length === 0} onClick={nuevaConversacion}>
              Nueva conversación
            </Boton>
            <Boton disabled={pendiente || mensajes.length === 0} onClick={() => setConfirmandoBorrado(true)}>
              Borrar historial
            </Boton>
          </div>
        </div>
        <Conversacion
          mensajes={mensajes}
          alReintentar={alReintentar}
          deshabilitado={pendiente}
          fin={fin}
          alSeguir={(pregunta) => enviar(pregunta)}
          antes={
            hayMas && (
              <div className="asistente-anteriores">
                <Boton disabled={cargandoAnteriores} onClick={verAnteriores}>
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
          onConfirmar={borrarHistorial}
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
