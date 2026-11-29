import { ErrorDeApi, TURNOS_DE_MEMORIA } from '@grifo/compartido/api';
import type { RespuestaAsistente, RevisionDeAvisos, TurnoAnterior, TurnoGuardado } from '@grifo/compartido/api';
import { hashKey, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { asistenteApi } from '../../consultas/cliente';
import { horaDeLima, hoyEnLima } from '../../componentes/texto';
import { CLAVE_AVISOS, useAvisosDelAsistente } from '../../consultas/useAvisosDelAsistente';
import { usePreguntar } from '../../consultas/usePreguntar';
import { pieDeRespuesta, seguirDesdeAviso } from './Conversacion';
import type { Mensaje } from './Conversacion';
import { ContextoDeChat } from './useChat';
import type { Gesto } from './useChat';

const NO_DISPONIBLE = 'El asistente no está disponible en este momento. Intenta en unos minutos.';

const ahora = () => horaDeLima(new Date().toISOString());
// Por el nombre, no por `instanceof DOMException`: el `fetch` y la ventana pueden ser de contextos distintos.
const esCancelacion = (error: unknown) => error instanceof Error && error.name === 'AbortError';

const SIN_DATOS = ['conversacion', 'fuera_de_alcance'];

/** Orden de gravedad del gesto de los no leídos: alerta > contento > tranquilo. */
const GRAVEDAD = { tranquilo: 0, contento: 1, alerta: 2 } as const;
type GestoDeMensaje = keyof typeof GRAVEDAD;

/** Un mensaje guardado sin `gesto` (un aviso de antes del 29/11/26) se lee como tranquilo. */
const gestoDe = (turno: TurnoGuardado): GestoDeMensaje => turno.respuesta.gesto ?? 'tranquilo';

/** La hora de un mensaje guardado: sola si es de hoy; con su día si es anterior. */
function horaDeGuardado(iso: string): string {
  const hora = horaDeLima(iso);
  const dia = iso.slice(0, 10);
  return dia === hoyEnLima() || dia.length < 10 ? hora : `${dia.slice(8, 10)}/${dia.slice(5, 7)} ${hora}`;
}

const conDatos = (respuesta: RespuestaAsistente) => respuesta.contexto != null && !SIN_DATOS.includes(respuesta.contexto.herramienta);

/**
 * La conversación con el asistente, montada en el `Marco`: la página y la burbuja comparten el mismo chat, y una
 * pregunta en curso no se corta al cambiar de pantalla. La conversación la guarda el asistente en su máquina, por
 * persona: al abrir el chat por primera vez se carga lo ya conversado y nada va al almacenamiento del navegador (puede
 * traer datos del personal); aquí vive solo en memoria.
 */
export function ChatProvider({ children }: { children: ReactNode }) {
  const { preguntar, pendiente, cancelar } = usePreguntar();
  const [mensajes, setMensajes] = useState<Mensaje[]>([]);
  const [texto, setTexto] = useState('');
  const [aviso, setAviso] = useState('');
  // Guarda contra el doble envío en el mismo instante (antes de que React pinte `pendiente`).
  const enviando = useRef(false);
  const siguienteId = useRef(1);
  // Los últimos turnos (pregunta + lo que el asistente eligió), para que entienda un «¿y ayer?». Solo en memoria.
  const turnos = useRef<TurnoAnterior[]>([]);
  // La siguiente pregunta empieza una conversación: se marca así en el historial guardado.
  const nueva = useRef(false);
  // El turno más viejo que ya se cargó del historial y si quedan anteriores.
  const [masViejo, setMasViejo] = useState<number | null>(null);
  const [hayMas, setHayMas] = useState(false);
  const [cargandoAnteriores, setCargandoAnteriores] = useState(false);
  // Al traer turnos más viejos no se baja al final: se está leyendo hacia arriba. Lo consume la vista que desplaza.
  const sinBajar = useRef(false);
  // Los turnos del historial que ya están en pantalla: un aviso llega por la revisión y también por el historial.
  const pintados = useRef(new Set<number>());
  // Lo ya conversado se pide una vez: al volver a abrir el chat ya está en memoria.
  const historial = useRef<'sin_cargar' | 'cargando' | 'cargado'>('sin_cargar');
  // Los gestos de lo que llegó sin leer (sin los propios) y el más grave de lo último que llegó.
  const [noLeidos, setNoLeidos] = useState<GestoDeMensaje[]>([]);
  const [ultimoNuevo, setUltimoNuevo] = useState<Mensaje | null>(null);
  const avisos = useAvisosDelAsistente().data;
  const consultas = useQueryClient();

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

  // Al abrir el chat por primera vez: lo ya conversado. Si el historial no responde (o el asistente aún no lo tiene), se
  // empieza en blanco y se vuelve a pedir la próxima vez que se abra.
  function cargarHistorial() {
    if (historial.current !== 'sin_cargar') return;
    historial.current = 'cargando';
    asistenteApi()
      .historial()
      .then((pagina) => {
        historial.current = 'cargado';
        if (pagina.turnos.length === 0) return;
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
      .catch(() => {
        historial.current = 'sin_cargar';
      });
  }

  /**
   * Lo que el asistente escribió por iniciativa propia (avisos, novedades), al final de la conversación. Lo ya pintado
   * se salta; lo nuevo que no es propio queda sin leer hasta que se marca todo como leído.
   */
  function recibir(guardados: ReadonlyArray<TurnoGuardado>) {
    const llegados = guardados.flatMap((turno) => {
      const deTurno = comoMensajes([turno], false);
      return deTurno.length > 0 ? [{ turno, mensajes: deTurno }] : [];
    });
    if (llegados.length === 0) return;
    turnos.current = [...turnos.current, ...guardados.filter((t) => conDatos(t.respuesta)).map(comoTurnoAnterior)].slice(-TURNOS_DE_MEMORIA);
    setMensajes((previos) => [...previos, ...llegados.flatMap((l) => l.mensajes)]);
    const ajenos = llegados.filter((l) => l.turno.respuesta.propio !== true);
    setNoLeidos((previos) => [...previos, ...ajenos.map((l) => gestoDe(l.turno))]);
    // El más grave; entre iguales, el más reciente. Su último mensaje es la respuesta del asistente.
    const masGrave = ajenos.reduce<(typeof ajenos)[number] | null>(
      (elegido, l) => (elegido === null || GRAVEDAD[gestoDe(l.turno)] >= GRAVEDAD[gestoDe(elegido.turno)] ? l : elegido),
      null,
    );
    setUltimoNuevo(masGrave === null ? null : masGrave.mensajes.at(-1)!);
  }

  // Los avisos que trae la revisión (el menú la mantiene en todas las pantallas) van a la conversación. Si la revisión
  // dice que no queda nada sin leer, lo que traiga tampoco cuenta.
  useEffect(() => {
    if (avisos === undefined) return;
    if (avisos.nuevos.length > 0) recibir(avisos.nuevos);
    if (avisos.sinLeer === 0) setNoLeidos([]);
    // `recibir` no depende de nada que cambie.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [avisos]);

  // Cada vez que se escribe `sinLeer: 0` en la caché de los avisos (al abrir el chat `useMarcarAvisosLeidos` lo hace,
  // aunque ya estuviera en cero) todo queda leído y el gesto vuelve a tranquilo.
  useEffect(
    () =>
      consultas.getQueryCache().subscribe((evento) => {
        if (evento.type !== 'updated' || evento.action.type !== 'success' || evento.query.queryHash !== hashKey(CLAVE_AVISOS)) return;
        if ((evento.query.state.data as RevisionDeAvisos | undefined)?.sinLeer === 0) setNoLeidos([]);
      }),
    [consultas],
  );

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

  async function borrar() {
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

  function reintentar(error: Extract<Mensaje, { tipo: 'error' }>) {
    const pregunta = mensajes.find((m) => m.id === error.reintentoDe);
    if (pregunta?.tipo !== 'persona') return;
    setMensajes((previos) => previos.filter((m) => m.id !== error.id));
    enviar(pregunta.texto, pregunta.id);
  }

  const gesto: Gesto = pendiente
    ? 'pensando'
    : noLeidos.reduce<GestoDeMensaje>((masGrave, g) => (GRAVEDAD[g] > GRAVEDAD[masGrave] ? g : masGrave), 'tranquilo');

  return (
    <ContextoDeChat
      value={{
        mensajes,
        pendiente,
        preguntar: (pregunta) => enviar(pregunta),
        cancelar,
        recibir,
        cargarHistorial,
        verAnteriores,
        hayMas,
        cargandoAnteriores,
        sinBajar,
        borrar,
        nuevaConversacion,
        reintentar,
        texto,
        setTexto,
        aviso,
        gesto,
        ultimoNuevo,
      }}
    >
      {children}
    </ContextoDeChat>
  );
}
