import type { components } from '../api/esquema';
import { ErrorDeApi } from '../api/errores';
import type { FuenteDeToken } from '../api/cliente';

export type Usuario = components['schemas']['UsuarioResponse'];
export type TerminalDeSesion = components['schemas']['TerminalDeSesion'];
type RespuestaDeToken = components['schemas']['TokenResponse'];

export type EstadoDeSesion =
  | { tipo: 'cargando' }
  | { tipo: 'anonima'; aviso?: string }
  /**
   * Solo con `reintentarRestauracion` (la terminal): la sesión no se pudo restaurar por la red o un 5xx. No es un
   * ingreso perdido: se reintenta sola y la cuenta puede seguir ocupada, así que no se pide el PIN.
   */
  | { tipo: 'sin-conexion' }
  /** `terminal` es la terminal donde se ingresó (null en el panel). */
  | { tipo: 'activa'; usuario: Usuario; terminal: TerminalDeSesion | null }
  /** Operador en una terminal cuyo ingreso espera la aprobación del administrador (4.2). */
  | { tipo: 'pendiente'; usuario: Usuario; terminal: TerminalDeSesion };

/** Cómo terminó la consulta de aprobación: `rechazada` también cubre «ya no hay ingreso que esperar». */
export type ResultadoDeAprobacion = 'aprobada' | 'esperando' | 'rechazada';

export type OpcionesGestor = {
  /** Prefijo de la API; vacío en el navegador (mismo origen). */
  base?: string;
  fetch?: typeof fetch;
  ahora?: () => number;
  /** Serializa las renovaciones entre pestañas; por defecto Web Locks. */
  bloquear?: <T>(fn: () => Promise<T>) => Promise<T>;
  /** Roles que pueden usar esta aplicación; sin valor, todos. */
  rolesPermitidos?: string[];
  /** Aviso cuando el rol no es de esta aplicación; por defecto el del panel. */
  avisoRolNoPermitido?: string;
  /**
   * Con `true`, si `restaurar()` falla por la red o un 5xx el estado es `sin-conexion` (no `anonima`) y se reintenta
   * al volver la red (`online`) y con esperas de 2, 4, 8, 16 y 30 s (luego cada 30 s); solo un 401 o 403 deja la
   * sesión anónima. Por omisión (el panel) un fallo termina anónima, como siempre.
   */
  reintentarRestauracion?: boolean;
};

export type GestorDeSesion = FuenteDeToken & {
  estado(): EstadoDeSesion;
  suscribir(fn: () => void): () => void;
  /** `desdeTerminal`: ingreso de la terminal; la API toma la credencial del equipo de su cookie. */
  iniciar(usuario: string, clave: string, opciones?: { desdeTerminal?: boolean }): Promise<void>;
  /** Ingreso del operador con su PIN (`POST /auth/login-pin`); la credencial del equipo va en su cookie. */
  iniciarConPin(usuarioId: number, pin: string): Promise<void>;
  /**
   * Con un ingreso pendiente, pregunta a la API si ya fue aprobado (`POST /auth/renovar`): `aprobada` deja la
   * sesión activa; `esperando` la deja pendiente; `rechazada` (también el 409 de otra pantalla) la cierra y
   * deja el motivo como aviso de la sesión anónima.
   */
  confirmarAprobacion(): Promise<ResultadoDeAprobacion>;
  restaurar(): Promise<void>;
  /** Cierra la sesión; con `aviso`, el ingreso lo muestra (por ejemplo «Tu contraseña cambió…»). */
  salir(aviso?: string, opciones?: OpcionesDeSalida): Promise<void>;
};

export type OpcionesDeSalida = {
  /**
   * Con `true`, si la API no confirma la salida (sin red o 5xx) lanza un error y la sesión sigue activa, para que la
   * terminal pida reintentar en vez de dejar la cuenta ocupada (backend 4.14). Por omisión la salida es de mejor esfuerzo.
   */
  exigirServidor?: boolean;
};

const MARGEN_MS = 60_000;
const AVISO_VENCIDA = 'Tu sesión venció; vuelve a iniciar sesión';
const AVISO_OPERADOR = 'Los operadores entran desde una terminal de playa';
const AVISO_CONFIRMADO_EN_OTRA = 'Tu ingreso ya se confirmó en otra pantalla; vuelve a ingresar con tu PIN';
const CABECERA = { 'X-Grifo-Cliente': 'navegador' };

function bloquearConLocks<T>(fn: () => Promise<T>): Promise<T> {
  if (typeof navigator === 'undefined' || !navigator.locks) return fn();
  // navigator.locks existe solo en contextos seguros (HTTPS o localhost); sin él las pestañas no se serializan.
  return navigator.locks.request('grifo-renovacion', fn);
}

async function errorDeApi(respuesta: Response): Promise<ErrorDeApi> {
  const problema = (await respuesta.json().catch(() => ({}))) as { title?: unknown; detail?: unknown };
  const texto = (v: unknown) => (typeof v === 'string' && v.trim() !== '' ? v : undefined);
  return new ErrorDeApi(
    respuesta.status,
    texto(problema.title) ?? respuesta.statusText,
    texto(problema.detail) ?? 'No se pudo completar la operación; inténtalo de nuevo',
  );
}

/**
 * Sesión del navegador: el token de acceso vive solo en memoria (la renovación usa la cookie HttpOnly).
 * Las renovaciones se unen dentro de la pestaña y se serializan entre pestañas con `bloquear`.
 */
export function crearGestorDeSesion(opciones: OpcionesGestor = {}): GestorDeSesion {
  const base = opciones.base ?? '';
  const ahora = opciones.ahora ?? Date.now;
  const bloquear = opciones.bloquear ?? bloquearConLocks;
  const enviar: typeof fetch = (...args) => (opciones.fetch ?? globalThis.fetch)(...args);

  let estado: EstadoDeSesion = { tipo: 'cargando' };
  let token: string | null = null;
  let venceEn = 0;
  let usuarioDelToken: Usuario = {};
  let terminalDelToken: TerminalDeSesion | null = null;
  let confirmacion: Promise<ResultadoDeAprobacion> | null = null;
  let otraVez = false;
  // Época de la sesión: sube al cerrarla o iniciarla; una renovación que termina en otra época se descarta.
  let epoca = 0;
  let renovacion: Promise<string | null> | null = null;
  // El último intento de renovar falló por la red o un 5xx (no por un rechazo de la API).
  let falloTransitorio = false;
  let reintento: ReturnType<typeof setTimeout> | null = null;
  let intentosDeRestauracion = 0;
  const oyentes = new Set<() => void>();

  const cambiar = (nuevo: EstadoDeSesion) => {
    estado = nuevo;
    oyentes.forEach((fn) => fn());
  };

  const rolPermitido = (usuario: Usuario) =>
    !opciones.rolesPermitidos || (usuario.rol !== undefined && opciones.rolesPermitidos.includes(usuario.rol));

  const guardar = (datos: RespuestaDeToken) => {
    token = datos.token ?? null;
    venceEn = ahora() + (datos.expiraEnSegundos ?? 0) * 1000;
    usuarioDelToken = datos.usuario ?? {};
    terminalDelToken = datos.terminal ?? null;
  };

  const alVolverLaRed = () => void intentarRestaurar();
  function detenerReintento() {
    if (reintento !== null) clearTimeout(reintento);
    reintento = null;
    intentosDeRestauracion = 0;
    if (typeof window !== 'undefined') window.removeEventListener('online', alVolverLaRed);
  }

  const olvidar = (aviso?: string) => {
    epoca++;
    detenerReintento();
    token = null;
    venceEn = 0;
    cambiar(aviso ? { tipo: 'anonima', aviso } : { tipo: 'anonima' });
  };

  const porVencer = () => token !== null && venceEn - ahora() < MARGEN_MS;

  /** Pide un acceso nuevo con la cookie; nunca lleva Authorization. */
  async function pedirRenovacion(): Promise<{ datos: RespuestaDeToken } | { rechazada: boolean; transitoria: boolean }> {
    try {
      const respuesta = await enviar(`${base}/api/v1/auth/renovar-sesion`, {
        method: 'POST',
        headers: CABECERA,
        credentials: 'same-origin',
      });
      if (respuesta.ok) return { datos: (await respuesta.json()) as RespuestaDeToken };
      return { rechazada: respuesta.status === 401, transitoria: respuesta.status >= 500 || respuesta.status === 408 || respuesta.status === 429 };
    } catch {
      return { rechazada: false, transitoria: true };
    }
  }

  /**
   * Renueva una sola vez por pestaña (promesa compartida) y una a la vez entre pestañas (`bloquear`).
   * `sigueHaciendoFalta` se vuelve a evaluar dentro del cerrojo: si otra renovación ya dejó un token
   * válido, se devuelve ese sin pedir otro.
   */
  function renovar(sigueHaciendoFalta: () => boolean, avisarSiVence: boolean): Promise<string | null> {
    renovacion ??= bloquear(async () => {
      if (!sigueHaciendoFalta()) return token;
      const epocaAlPedir = epoca;
      const resultado = await pedirRenovacion();
      // La sesión se cerró o se inició otra mientras volaba la petición: el resultado ya no vale.
      if (epoca !== epocaAlPedir) return token;
      if ('datos' in resultado) {
        falloTransitorio = false;
        guardar(resultado.datos);
        return token;
      }
      falloTransitorio = resultado.transitoria;
      // Solo un 401 cierra la sesión; un fallo de red deja el estado como está.
      if (resultado.rechazada) olvidar(avisarSiVence ? AVISO_VENCIDA : undefined);
      return null;
    }).finally(() => {
      renovacion = null;
    });
    return renovacion;
  }

  /**
   * Deja la sesión activa (o pendiente, si la terminal espera la aprobación) con el usuario del último token,
   * o la cierra si su rol no es de esta aplicación.
   */
  async function entrar(): Promise<void> {
    if (!rolPermitido(usuarioDelToken)) {
      await cerrar(opciones.avisoRolNoPermitido ?? AVISO_OPERADOR);
    } else if (terminalDelToken?.estado === 'PENDIENTE') {
      cambiar({ tipo: 'pendiente', usuario: usuarioDelToken, terminal: terminalDelToken });
    } else {
      cambiar({ tipo: 'activa', usuario: usuarioDelToken, terminal: terminalDelToken });
    }
  }

  /** POST de ingreso (contraseña o PIN): guarda el token y entra; un rechazo lanza ErrorDeApi. */
  async function ingresar(ruta: string, cuerpo: Record<string, unknown>): Promise<void> {
    const respuesta = await enviar(`${base}${ruta}`, {
      method: 'POST',
      headers: { ...CABECERA, 'Content-Type': 'application/json' },
      credentials: 'same-origin',
      body: JSON.stringify(cuerpo),
    });
    if (!respuesta.ok) throw await errorDeApi(respuesta);
    const datos = (await respuesta.json()) as RespuestaDeToken;
    epoca++;
    guardar(datos);
    await entrar();
  }

  async function consultarAprobacion(): Promise<ResultadoDeAprobacion> {
    const usado = token;
    const epocaAlPedir = epoca;
    let respuesta: Response;
    try {
      respuesta = await enviar(`${base}/api/v1/auth/renovar`, {
        method: 'POST',
        headers: { ...CABECERA, Authorization: `Bearer ${usado}` },
        credentials: 'same-origin',
      });
    } catch {
      return 'esperando'; // sin red: se vuelve a preguntar
    }
    // La sesión se cerró o se inició otra mientras volaba la petición: el resultado ya no vale.
    if (epoca !== epocaAlPedir) return 'esperando';
    if (respuesta.ok) {
      guardar((await respuesta.json()) as RespuestaDeToken);
      await entrar();
      return estado.tipo === 'activa' ? 'aprobada' : 'rechazada';
    }
    if (respuesta.status === 422) return 'esperando';
    if (respuesta.status === 403) {
      await cerrar((await errorDeApi(respuesta)).detalle);
      return 'rechazada';
    }
    if (respuesta.status === 409) {
      await cerrar(AVISO_CONFIRMADO_EN_OTRA);
      return 'rechazada';
    }
    if (respuesta.status === 401) {
      // El motivo de la API («Tu cuenta está desactivada…») si lo trae; si no, el aviso de siempre.
      const problema = (await respuesta.json().catch(() => ({}))) as { detail?: unknown };
      olvidar(typeof problema.detail === 'string' && problema.detail.trim() !== '' ? problema.detail : AVISO_VENCIDA);
      return 'rechazada';
    }
    return 'esperando'; // 5xx u otro fallo pasajero
  }

  async function llamarSalir(): Promise<Response> {
    return enviar(`${base}/api/v1/auth/salir`, {
      method: 'POST',
      headers: { ...CABECERA, Authorization: `Bearer ${token}` },
      credentials: 'same-origin',
    });
  }

  /** Cierra la sesión en el servidor y termina anónima; con `exigirServidor`, solo si la API respondió (ver `OpcionesDeSalida`). */
  async function cerrar(aviso?: string, opciones: OpcionesDeSalida = {}): Promise<void> {
    const exigir = opciones.exigirServidor === true;
    try {
      if (token !== null) {
        if (porVencer()) await renovar(porVencer, false);
        if (token !== null) {
          const usado = token;
          let respuesta = await llamarSalir();
          if (respuesta.status === 401 && token !== null) {
            if ((await renovar(() => token === usado, false)) !== null) respuesta = await llamarSalir();
          }
          // Con `exigirServidor` solo vale un 2xx o un 401 cuya renovación el servidor rechazó (la sesión ya no existía).
          if (exigir && !respuesta.ok && !(respuesta.status === 401 && token === null)) {
            throw new Error('No se pudo cerrar la sesión en el servidor');
          }
        }
      }
    } catch (error) {
      // Sin red igual se descarta la sesión local, salvo que se exija la confirmación del servidor.
      if (exigir) throw error;
    }
    olvidar(aviso);
  }

  const ESPERAS_DE_RESTAURACION_S = [2, 4, 8, 16, 30];

  // Una sola restauración a la vez: el botón «Reintentar» y el evento `online` pueden llegar juntos.
  let restaurando: Promise<void> | null = null;

  /** Restaura la sesión con la cookie; ver `reintentarRestauracion` para lo que pasa si falla por la red. */
  function intentarRestaurar(): Promise<void> {
    restaurando ??= restaurarUnaVez().finally(() => {
      restaurando = null;
    });
    return restaurando;
  }

  async function restaurarUnaVez(): Promise<void> {
    if (reintento !== null) clearTimeout(reintento);
    reintento = null;
    falloTransitorio = false;
    await renovar(() => true, false);
    if (token !== null) {
      detenerReintento();
      await entrar();
      return;
    }
    if (opciones.reintentarRestauracion === true && falloTransitorio) {
      if (estado.tipo !== 'sin-conexion') {
        cambiar({ tipo: 'sin-conexion' });
        if (typeof window !== 'undefined') window.addEventListener('online', alVolverLaRed);
      }
      const espera = ESPERAS_DE_RESTAURACION_S[Math.min(intentosDeRestauracion, ESPERAS_DE_RESTAURACION_S.length - 1)]! * 1000;
      intentosDeRestauracion += 1;
      reintento = setTimeout(() => void intentarRestaurar(), espera);
      return;
    }
    // Sin cookie válida (401/403) o, sin la opción, sin red: se entra como anónima, sin aviso.
    if (estado.tipo === 'cargando' || estado.tipo === 'sin-conexion') olvidar();
  }

  return {
    estado: () => estado,
    suscribir(fn) {
      oyentes.add(fn);
      return () => {
        oyentes.delete(fn);
      };
    },

    async token() {
      if (porVencer()) {
        const nuevo = await renovar(porVencer, true);
        return nuevo ?? token;
      }
      return token;
    },

    async renovarTrasRechazo(rechazado) {
      // Si alguien ya renovó mientras la petición volaba, basta con el token actual.
      // Sin sesión (token null) tampoco se renueva: la sesión ya terminó y no debe revivir.
      if (token === null || token !== rechazado) return token;
      return renovar(() => token !== null && token === rechazado, true);
    },

    iniciar(usuario, clave, opciones) {
      return ingresar('/api/v1/auth/login', {
        username: usuario,
        password: clave,
        ...(opciones?.desdeTerminal === true && { desdeTerminal: true }),
      });
    },

    iniciarConPin: (usuarioId, pin) => ingresar('/api/v1/auth/login-pin', { usuarioId, pin }),

    confirmarAprobacion() {
      if (estado.tipo === 'activa') return Promise.resolve('aprobada');
      if (estado.tipo !== 'pendiente') return Promise.resolve('rechazada');
      // El aviso en vivo y el respaldo de 30 s pueden coincidir: una sola consulta a la vez (dos seguidas con
      // el ingreso ya cambiado darían 409). Si otra petición llega con una en vuelo, esa pudo salir antes de
      // la aprobación: si termina en `esperando`, se pregunta una vez más.
      if (confirmacion) {
        otraVez = true;
        return confirmacion;
      }
      confirmacion = (async () => {
        let resultado: ResultadoDeAprobacion;
        do {
          otraVez = false;
          resultado = await consultarAprobacion();
        } while (resultado === 'esperando' && otraVez && estado.tipo === 'pendiente');
        return resultado;
      })().finally(() => {
        confirmacion = null;
      });
      return confirmacion;
    },

    restaurar: () => intentarRestaurar(),

    salir: (aviso, opciones) => cerrar(aviso, opciones),
  };
}
