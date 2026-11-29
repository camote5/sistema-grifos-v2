// Conexión de avisos en vivo (SSE) con reconexión y ticket nuevo en cada intento (docs/v2/frontend.md §6).

/**
 * Los avisos del administrador sobre terminales: `pendientes` (al conectarse, con los totales), `solicitud` y
 * `resuelta` (ingreso de un operador), `activacion` y `activacion-resuelta` (equipo que pide activarse). Al
 * operador que espera su aprobación le llega `aprobada` o `rechazada` (también al conectarse, si ya se resolvió).
 * `novedad`: la sede anotó algo para PetroIA (backend 4.29); solo lo escucha el panel, la terminal no se suscribe.
 */
export type EventoEnVivo =
  | 'venta'
  | 'comprobante'
  | 'caja'
  | 'precio'
  | 'bloqueo'
  | 'pendientes'
  | 'solicitud'
  | 'resuelta'
  | 'activacion'
  | 'activacion-resuelta'
  | 'aprobada'
  | 'rechazada'
  | 'novedad';
export type EstadoDeConexion = 'conectando' | 'en-vivo' | 'respaldo';

export const EVENTOS: readonly EventoEnVivo[] = [
  'venta',
  'comprobante',
  'caja',
  'precio',
  'bloqueo',
  'pendientes',
  'solicitud',
  'resuelta',
  'activacion',
  'activacion-resuelta',
  'aprobada',
  'rechazada',
  'novedad',
];

export interface OpcionesDeConexion {
  /** Pide un ticket de un solo uso; si falla cuenta como un intento fallido. */
  pedirTicket(): Promise<string>;
  abrir?: ((url: string) => EventSource) | undefined;
  /** Esperas entre reintentos, en segundos; la última se repite. */
  esperas?: number[] | undefined;
}

export interface Conexion {
  iniciar(): void;
  cerrar(): void;
  /** Devuelve la función que quita el oyente. */
  alRecibir(evento: EventoEnVivo, fn: () => void): () => void;
  alCambiarEstado(fn: (estado: EstadoDeConexion) => void): () => void;
  estado(): EstadoDeConexion;
}

const ESPERAS_POR_DEFECTO = [1, 2, 4, 8, 15, 30];

export function crearConexion(opciones: OpcionesDeConexion): Conexion {
  const abrir = opciones.abrir ?? ((url: string) => new EventSource(url));
  const esperas = opciones.esperas?.length ? opciones.esperas : ESPERAS_POR_DEFECTO;

  const oyentes = new Map<EventoEnVivo, Set<() => void>>();
  const observadores = new Set<(estado: EstadoDeConexion) => void>();
  let estado: EstadoDeConexion = 'conectando';
  let activa = false;
  // Cada iniciar/cerrar sube la generación: una respuesta de ticket tardía de una generación vieja se descarta.
  let generacion = 0;
  let fuente: EventSource | null = null;
  let temporizador: ReturnType<typeof setTimeout> | null = null;
  let fallos = 0;

  function cambiar(nuevo: EstadoDeConexion) {
    if (nuevo === estado) return;
    estado = nuevo;
    observadores.forEach((fn) => fn(nuevo));
  }

  function cerrarFuente() {
    fuente?.close();
    fuente = null;
  }

  function fallar(gen: number) {
    if (!activa || gen !== generacion) return;
    cerrarFuente();
    cambiar('respaldo');
    const espera = esperas[Math.min(fallos, esperas.length - 1)]! * 1000;
    fallos += 1;
    temporizador = setTimeout(() => {
      temporizador = null;
      void intentar(gen);
    }, espera);
  }

  async function intentar(gen: number) {
    let ticket: string;
    try {
      ticket = await opciones.pedirTicket();
    } catch {
      fallar(gen);
      return;
    }
    if (!activa || gen !== generacion) return;
    const nueva = abrir(`/api/v1/eventos?ticket=${encodeURIComponent(ticket)}`);
    fuente = nueva;
    nueva.addEventListener('open', () => {
      if (fuente !== nueva) return;
      fallos = 0;
      cambiar('en-vivo');
    });
    nueva.addEventListener('error', () => {
      if (fuente !== nueva) return;
      fallar(gen);
    });
    for (const evento of EVENTOS) {
      nueva.addEventListener(evento, () => {
        if (fuente !== nueva) return;
        oyentes.get(evento)?.forEach((fn) => fn());
      });
    }
  }

  return {
    iniciar() {
      if (activa) return;
      activa = true;
      generacion += 1;
      fallos = 0;
      void intentar(generacion);
    },
    cerrar() {
      activa = false;
      generacion += 1;
      if (temporizador) clearTimeout(temporizador);
      temporizador = null;
      cerrarFuente();
    },
    alRecibir(evento, fn) {
      const conjunto = oyentes.get(evento) ?? new Set();
      conjunto.add(fn);
      oyentes.set(evento, conjunto);
      return () => conjunto.delete(fn);
    },
    alCambiarEstado(fn) {
      observadores.add(fn);
      return () => observadores.delete(fn);
    },
    estado: () => estado,
  };
}
