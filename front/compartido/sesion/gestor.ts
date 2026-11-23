import type { components } from '../api/esquema';
import { ErrorDeApi } from '../api/errores';
import type { FuenteDeToken } from '../api/cliente';

export type Usuario = components['schemas']['UsuarioResponse'];
type RespuestaDeToken = components['schemas']['TokenResponse'];

export type EstadoDeSesion =
  | { tipo: 'cargando' }
  | { tipo: 'anonima'; aviso?: string }
  | { tipo: 'activa'; usuario: Usuario };

export type OpcionesGestor = {
  /** Prefijo de la API; vacío en el navegador (mismo origen). */
  base?: string;
  fetch?: typeof fetch;
  ahora?: () => number;
  /** Serializa las renovaciones entre pestañas; por defecto Web Locks. */
  bloquear?: <T>(fn: () => Promise<T>) => Promise<T>;
  /** Roles que pueden usar esta aplicación; sin valor, todos. */
  rolesPermitidos?: string[];
};

export type GestorDeSesion = FuenteDeToken & {
  estado(): EstadoDeSesion;
  suscribir(fn: () => void): () => void;
  iniciar(usuario: string, clave: string): Promise<void>;
  restaurar(): Promise<void>;
  /** Cierra la sesión; con `aviso`, el ingreso lo muestra (por ejemplo «Tu contraseña cambió…»). */
  salir(aviso?: string): Promise<void>;
};

const MARGEN_MS = 60_000;
const AVISO_VENCIDA = 'Tu sesión venció; vuelve a iniciar sesión';
const AVISO_OPERADOR = 'Los operadores entran desde una terminal de playa';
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
  // Época de la sesión: sube al cerrarla o iniciarla; una renovación que termina en otra época se descarta.
  let epoca = 0;
  let renovacion: Promise<string | null> | null = null;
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
  };

  const olvidar = (aviso?: string) => {
    epoca++;
    token = null;
    venceEn = 0;
    cambiar(aviso ? { tipo: 'anonima', aviso } : { tipo: 'anonima' });
  };

  const porVencer = () => token !== null && venceEn - ahora() < MARGEN_MS;

  /** Pide un acceso nuevo con la cookie; nunca lleva Authorization. */
  async function pedirRenovacion(): Promise<{ datos: RespuestaDeToken } | { rechazada: boolean }> {
    try {
      const respuesta = await enviar(`${base}/api/v1/auth/renovar-sesion`, {
        method: 'POST',
        headers: CABECERA,
        credentials: 'same-origin',
      });
      if (respuesta.ok) return { datos: (await respuesta.json()) as RespuestaDeToken };
      return { rechazada: respuesta.status === 401 };
    } catch {
      return { rechazada: false };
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
        guardar(resultado.datos);
        return token;
      }
      // Solo un 401 cierra la sesión; un fallo de red deja el estado como está.
      if (resultado.rechazada) olvidar(avisarSiVence ? AVISO_VENCIDA : undefined);
      return null;
    }).finally(() => {
      renovacion = null;
    });
    return renovacion;
  }

  /** Deja la sesión activa con el usuario del último token, o la cierra si su rol no es de esta aplicación. */
  async function entrar(): Promise<void> {
    if (rolPermitido(usuarioDelToken)) cambiar({ tipo: 'activa', usuario: usuarioDelToken });
    else await cerrar(AVISO_OPERADOR);
  }

  async function llamarSalir(): Promise<Response> {
    return enviar(`${base}/api/v1/auth/salir`, {
      method: 'POST',
      headers: { ...CABECERA, Authorization: `Bearer ${token}` },
      credentials: 'same-origin',
    });
  }

  /** Cierra la sesión en el servidor (mejor esfuerzo) y termina anónima pase lo que pase. */
  async function cerrar(aviso?: string): Promise<void> {
    try {
      if (token !== null) {
        if (porVencer()) await renovar(porVencer, false);
        if (token !== null) {
          const usado = token;
          let respuesta = await llamarSalir();
          if (respuesta.status === 401 && token !== null) {
            if ((await renovar(() => token === usado, false)) !== null) respuesta = await llamarSalir();
          }
        }
      }
    } catch {
      // Sin red igual se descarta la sesión local.
    } finally {
      olvidar(aviso);
    }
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

    async iniciar(usuario, clave) {
      const respuesta = await enviar(`${base}/api/v1/auth/login`, {
        method: 'POST',
        headers: { ...CABECERA, 'Content-Type': 'application/json' },
        credentials: 'same-origin',
        body: JSON.stringify({ username: usuario, password: clave }),
      });
      if (!respuesta.ok) throw await errorDeApi(respuesta);
      const datos = (await respuesta.json()) as RespuestaDeToken;
      epoca++;
      guardar(datos);
      await entrar();
    },

    async restaurar() {
      await renovar(() => true, false);
      if (token === null) {
        // Sin cookie válida (401) o sin red: se entra como anónima, sin aviso.
        if (estado.tipo === 'cargando') olvidar();
        return;
      }
      await entrar();
    },

    salir: (aviso) => cerrar(aviso),
  };
}
