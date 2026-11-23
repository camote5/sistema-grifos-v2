import { crearAsistente, crearClienteApi } from '@grifo/compartido/api';
import type { FuenteDeToken } from '@grifo/compartido/api';

type ClienteApi = ReturnType<typeof crearClienteApi>;
type AsistenteApi = ReturnType<typeof crearAsistente>;

/*
 * Cliente único de la API del panel. Es un módulo (no un contexto: frontend.md §3.5 limita los
 * contextos a sesión, terminal y conexión en vivo): `App` lo crea una vez con el gestor de sesión y
 * los hooks de consultas de las secciones lo leen con `clienteApi()`.
 */
let cliente: ClienteApi | null = null;
let asistente: AsistenteApi | null = null;

export function iniciarClienteApi(sesion: FuenteDeToken, base = ''): ClienteApi {
  cliente = crearClienteApi(sesion, { base });
  asistente = crearAsistente(sesion, { base });
  return cliente;
}

export function clienteApi(): ClienteApi {
  if (!cliente) throw new Error('clienteApi() se usó antes de iniciarClienteApi()');
  return cliente;
}

/** El asistente de IA (servicio `ia/`, fuera del OpenAPI): mismo `fetch` con sesión que `clienteApi()`. */
export function asistenteApi(): AsistenteApi {
  if (!asistente) throw new Error('asistenteApi() se usó antes de iniciarClienteApi()');
  return asistente;
}
