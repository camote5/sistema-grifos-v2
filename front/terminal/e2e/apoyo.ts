import type { BrowserContext } from '@playwright/test';

/**
 * Lo que las pruebas hacen como administrador, hablando con la API directamente (sin la cabecera del
 * navegador: así no usa ni deja cookies). Los datos llevan un sufijo aleatorio para poder repetir la corrida.
 */
export const API = process.env.GRIFO_API_URL ?? 'http://localhost:8092';
export const TERMINAL_URL = 'http://localhost:5175';
export const PANEL_URL = 'http://localhost:5176';
export const ADMIN_USUARIO = process.env.GRIFO_E2E_ADMIN_USUARIO ?? 'admin';

const CLAVE_DE_OPERADOR = 'clave-e2e-segura-123';
const PIN = '7391';

export type Operador = { usuarioId: number; username: string; password: string; pin: string; nombre: string };

export function adminClave(): string {
  const clave = process.env.GRIFO_E2E_ADMIN_CLAVE;
  if (!clave) throw new Error('Falta GRIFO_E2E_ADMIN_CLAVE: la clave del administrador de la base de pruebas');
  return clave;
}

export const sufijo = () => Math.random().toString(36).slice(2, 8);

async function pedir<T>(ruta: string, token: string | null, cuerpo?: unknown, metodo = 'POST'): Promise<T> {
  const respuesta = await fetch(`${API}${ruta}`, {
    method: metodo,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    ...(cuerpo === undefined ? {} : { body: JSON.stringify(cuerpo) }),
  });
  const texto = await respuesta.text();
  if (!respuesta.ok) throw new Error(`${metodo} ${ruta} respondió ${respuesta.status}: ${texto}`);
  return (texto ? JSON.parse(texto) : undefined) as T;
}

let tokenGuardado: string | null = null;

export async function tokenDeAdmin(): Promise<string> {
  if (tokenGuardado) return tokenGuardado;
  const datos = await pedir<{ token: string }>('/api/v1/auth/login', null, { username: ADMIN_USUARIO, password: adminClave() });
  tokenGuardado = datos.token;
  return tokenGuardado;
}

/** Un trabajador con cuenta OPERADOR y PIN. El nombre completo es único por corrida. */
export async function crearOperador(): Promise<Operador> {
  const token = await tokenDeAdmin();
  const marca = sufijo();
  const dni = String(Math.floor(10_000_000 + Math.random() * 89_999_999));
  const trabajador = await pedir<{ id: number }>('/api/v1/trabajadores', token, { dni, nombres: 'Rosa', apellidos: `E2E ${marca}` });
  const username = `e2e.${marca}`;
  const usuario = await pedir<{ id: number }>('/api/v1/usuarios', token, {
    username,
    password: CLAVE_DE_OPERADOR,
    rol: 'OPERADOR',
    trabajadorId: trabajador.id,
  });
  await pedir(`/api/v1/usuarios/${usuario.id}/pin`, token, { pin: PIN });
  return { usuarioId: usuario.id, username, password: CLAVE_DE_OPERADOR, pin: PIN, nombre: `Rosa E2E ${marca}` };
}

/** Aprueba la solicitud de activación de ese equipo (por su referencia) en la terminal de la isla 1 y devuelve el código. */
export async function aprobarActivacion(referencia: string): Promise<string> {
  const token = await tokenDeAdmin();
  const pendientes = await pedir<Array<{ id: number; referencia: string }>>('/api/v1/terminales/activaciones', token, undefined, 'GET');
  const solicitud = pendientes.find((p) => p.referencia === referencia);
  if (!solicitud) throw new Error(`No hay una solicitud de activación con la referencia «${referencia}»`);
  const terminales = await pedir<Array<{ id: number; numero: number | null; activo: boolean }>>('/api/v1/terminales', token, undefined, 'GET');
  const terminal = terminales.filter((t) => t.activo && t.numero !== null).sort((a, b) => (a.numero ?? 0) - (b.numero ?? 0))[0];
  if (!terminal) throw new Error('No hay una terminal activa a la que vincular el equipo');
  const respuesta = await pedir<{ codigo: string }>(`/api/v1/terminales/activaciones/${solicitud.id}/aprobar`, token, { terminalId: terminal.id });
  return respuesta.codigo;
}

/**
 * Deja el contexto con un equipo ya activado, sin pasar por la pantalla: pide la activación, la aprueba y canjea el
 * código con las cookies del propio contexto (lo mismo que hace la terminal, con la cabecera del navegador).
 */
export async function activarEquipo(contexto: BrowserContext): Promise<void> {
  const referencia = `Equipo e2e ${sufijo()}`;
  const cabeceras = { 'X-Grifo-Cliente': 'navegador' };
  const creada = await contexto.request.post(`${TERMINAL_URL}/api/v1/activacion/solicitudes`, { headers: cabeceras, data: { referencia } });
  if (!creada.ok()) throw new Error(`Pedir la activación respondió ${creada.status()}: ${await creada.text()}`);
  const { solicitudId } = (await creada.json()) as { solicitudId: number };
  const codigo = await aprobarActivacion(referencia);
  const canje = await contexto.request.post(`${TERMINAL_URL}/api/v1/activacion/canje`, { headers: cabeceras, data: { solicitudId, codigo } });
  if (!canje.ok()) throw new Error(`Canjear el código respondió ${canje.status()}: ${await canje.text()}`);
}

type IngresoPendiente = { sesionId: number; usuarioId: number };

/** El ingreso pendiente de ese operador (espera hasta 10 s a que aparezca). */
async function pendienteDe(usuarioId: number): Promise<IngresoPendiente> {
  const token = await tokenDeAdmin();
  for (let intento = 0; intento < 20; intento++) {
    const lista = await pedir<IngresoPendiente[]>('/api/v1/terminales/solicitudes', token, undefined, 'GET');
    const encontrado = lista.find((s) => s.usuarioId === usuarioId);
    if (encontrado) return encontrado;
    await new Promise((listo) => setTimeout(listo, 500));
  }
  throw new Error(`El ingreso de ${usuarioId} no aparece entre las solicitudes pendientes`);
}

export async function aprobarIngreso(usuarioId: number): Promise<void> {
  const { sesionId } = await pendienteDe(usuarioId);
  await pedir(`/api/v1/terminales/sesiones/${sesionId}/aprobar`, await tokenDeAdmin());
}

export async function rechazarIngreso(usuarioId: number, motivo: string): Promise<void> {
  const { sesionId } = await pendienteDe(usuarioId);
  await pedir(`/api/v1/terminales/sesiones/${sesionId}/rechazar`, await tokenDeAdmin(), { motivo });
}

/** Cierra las sesiones abiertas de esos operadores: la terminal queda libre para la prueba siguiente. */
export async function liberarTerminal(...usuarioIds: number[]): Promise<void> {
  const token = await tokenDeAdmin();
  for (const usuarioId of usuarioIds) {
    const sesiones = await pedir<Array<{ id?: number; sesionId?: number; fin: string | null }>>(
      `/api/v1/terminales/sesiones?usuarioId=${usuarioId}`,
      token,
      undefined,
      'GET',
    );
    for (const sesion of sesiones.filter((s) => s.fin === null)) {
      await pedir(`/api/v1/terminales/sesiones/${sesion.sesionId ?? sesion.id}/cerrar`, token).catch(() => undefined);
    }
  }
}

/** Lo que una venta de prueba necesita: el RUC de un cliente con línea activa y la placa de su unidad. */
export type DatosDeVenta = { ruc: string; placa: string; combustible: string; precio: string };

type Isla = { id: number; surtidores: Array<{ id: number; mangueras: Array<{ productoCodigo: string }> }> };

const CODIGO_COMBUSTIBLE = 'E2EREG';
const CODIGO_TANQUE = 'E2E-T1';
const RUC_DE_PRUEBA = '20131312955';

/**
 * Deja en la base de pruebas lo mínimo para vender, por la API y sin repetir lo que ya existe (se puede correr varias
 * veces): un combustible «Regular» a S/ 20.90, su tanque, una manguera en la isla de la terminal, un cliente con RUC,
 * línea activa y una unidad con placa.
 */
export async function prepararVenta(): Promise<DatosDeVenta> {
  const token = await tokenDeAdmin();
  const productos = await pedir<Array<{ id: number; codigo: string }>>('/api/v1/productos', token, undefined, 'GET');
  const producto =
    productos.find((p) => p.codigo === CODIGO_COMBUSTIBLE) ??
    (await pedir<{ id: number }>('/api/v1/productos', token, {
      codigo: CODIGO_COMBUSTIBLE,
      nombre: 'Regular',
      tipo: 'COMBUSTIBLE',
      unidad: 'GAL',
      precio: 20.9,
      letraRamal: 'R',
    }));

  const tanques = await pedir<Array<{ id: number; codigo: string; ramales: Array<{ id: number }> }>>('/api/v1/tanques', token, undefined, 'GET');
  const tanque =
    tanques.find((t) => t.codigo === CODIGO_TANQUE) ??
    (await pedir<{ id: number; ramales: Array<{ id: number }> }>('/api/v1/tanques', token, {
      estacionId: 1,
      codigo: CODIGO_TANQUE,
      productoId: producto.id,
      capacidadGal: 10_000,
      nivelMinimoGal: 100,
      nivelCriticoGal: 50,
      ramales: 1,
    }));

  // La manguera va en la isla de la terminal que se activa (la de menor número).
  const terminales = await pedir<Array<{ islaId: number; numero: number | null; activo: boolean }>>('/api/v1/terminales', token, undefined, 'GET');
  const terminal = terminales.filter((t) => t.activo && t.numero !== null).sort((a, b) => (a.numero ?? 0) - (b.numero ?? 0))[0];
  if (!terminal) throw new Error('No hay una terminal activa en la base de pruebas');
  const islas = await pedir<Isla[]>('/api/v1/islas', token, undefined, 'GET');
  const isla = islas.find((i) => i.id === terminal.islaId);
  const surtidor = isla?.surtidores[0];
  if (!isla || !surtidor) throw new Error('La isla de la terminal no tiene surtidor');
  if (!surtidor.mangueras.some((m) => m.productoCodigo === CODIGO_COMBUSTIBLE)) {
    await pedir(`/api/v1/islas/${isla.id}/surtidores/${surtidor.id}/mangueras`, token, { ramalId: tanque.ramales[0]!.id });
  }

  const clientes = await pedir<Array<{ id: number; ruc: string }>>('/api/v1/clientes', token, undefined, 'GET');
  const cliente = clientes.find((c) => c.ruc === RUC_DE_PRUEBA) ?? (await pedir<{ id: number }>('/api/v1/clientes', token, { ruc: RUC_DE_PRUEBA, limiteCredito: 50_000 }));
  const unidades = await pedir<Array<{ placa: string }>>(`/api/v1/clientes/${cliente.id}/unidades`, token, undefined, 'GET');
  const unidad = unidades[0] ?? (await pedir<{ placa: string }>(`/api/v1/clientes/${cliente.id}/unidades`, token, { placa: 'E2E-001', descripcion: 'Camión de prueba' }));
  return { ruc: RUC_DE_PRUEBA, placa: unidad.placa, combustible: 'Regular', precio: '20.90' };
}

export type VentaDeApi = {
  id: number;
  uuid: string;
  total: number;
  estado: string;
  items: Array<{ galones: number; importe: number; producto: string }>;
  pagos: Array<{ medio: string; monto: number }>;
  placa: string | null;
  kilometraje: number | null;
};

/** Las ventas de una caja, contadas por la API (no por la pantalla). */
export async function ventasDeCaja(cajaId: number): Promise<VentaDeApi[]> {
  return pedir<VentaDeApi[]>(`/api/v1/ventas?cajaId=${cajaId}`, await tokenDeAdmin(), undefined, 'GET');
}

/** El administrador cambia el precio del combustible de prueba (`PUT /productos/{id}/precio`): la terminal lo recibe en vivo. */
export async function cambiarPrecioDelCombustible(precio: number): Promise<void> {
  const token = await tokenDeAdmin();
  const productos = await pedir<Array<{ id: number; codigo: string }>>('/api/v1/productos', token, undefined, 'GET');
  const producto = productos.find((p) => p.codigo === CODIGO_COMBUSTIBLE);
  if (!producto) throw new Error('Falta el combustible de prueba: corre prepararVenta() antes');
  await pedir(`/api/v1/productos/${producto.id}/precio`, token, { precio }, 'PUT');
}

/** El administrador bloquea o desbloquea la estación 1 (`POST /estaciones/{id}/bloqueo`). */
export async function bloquearEstacion(bloquear: boolean, motivo = 'Cierre de inventario'): Promise<void> {
  await pedir('/api/v1/estaciones/1/bloqueo', await tokenDeAdmin(), { bloquear, ...(bloquear && { motivo }) });
}
