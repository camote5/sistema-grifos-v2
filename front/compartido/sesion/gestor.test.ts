import { http, HttpResponse, delay } from 'msw';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { crearClienteApi } from '../api/cliente';
import { ErrorDeApi } from '../api/errores';
import { servidor } from '../pruebas/preparar';
import { crearGestorDeSesion } from './gestor';

const BASE = 'http://api.prueba';
const USUARIO = { id: 1, username: 'ana', nombre: 'Ana', rol: 'ADMIN', activo: true };

function respuestaToken(token: string, rol = 'ADMIN', expira = 900) {
  return HttpResponse.json({
    token,
    tipo: 'Bearer',
    expiraEnSegundos: expira,
    usuario: { ...USUARIO, rol },
    terminal: null,
  });
}

function reloj() {
  const r = { ms: 1_000_000, ahora: () => r.ms };
  return r;
}

function crear(extra: Parameters<typeof crearGestorDeSesion>[0] = {}) {
  const r = reloj();
  const gestor = crearGestorDeSesion({ base: BASE, ahora: r.ahora, rolesPermitidos: ['ADMIN'], ...extra });
  return { gestor, r };
}

const sinAuth = (request: Request) => expect(request.headers.has('Authorization')).toBe(false);

describe('gestor de sesion', () => {
  it('iniciar hace login, queda activa y no guarda nada en el navegador', async () => {
    let cuerpo: unknown;
    let cliente: string | null = null;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, async ({ request }) => {
        cuerpo = await request.json();
        cliente = request.headers.get('X-Grifo-Cliente');
        return respuestaToken('t0');
      }),
    );
    const { gestor } = crear();
    expect(gestor.estado()).toEqual({ tipo: 'cargando' });
    await gestor.iniciar('ana', 'secreta');
    expect(cuerpo).toEqual({ username: 'ana', password: 'secreta' });
    expect(cliente).toBe('navegador');
    expect(gestor.estado()).toEqual({ tipo: 'activa', usuario: { ...USUARIO }, terminal: null });
    expect(await gestor.token()).toBe('t0');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('un login rechazado lanza ErrorDeApi con el detalle y no cambia el estado', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () =>
        HttpResponse.json({ title: 'No autorizado', status: 401, detail: 'Clave incorrecta; te quedan 4 intentos' }, { status: 401 }),
      ),
    );
    const { gestor } = crear();
    const error = await gestor.iniciar('ana', 'mala').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ErrorDeApi);
    expect(error).toMatchObject({ estado: 401, detalle: 'Clave incorrecta; te quedan 4 intentos' });
    expect(gestor.estado().tipo).not.toBe('activa');
  });

  it('token() con mas de 60 s de vida no renueva; con menos renueva antes de devolver', async () => {
    let renovaciones = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'ADMIN', 900)),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, ({ request }) => {
        sinAuth(request);
        renovaciones++;
        return respuestaToken('t1');
      }),
    );
    const { gestor, r } = crear();
    await gestor.iniciar('ana', 'x');
    r.ms += 800_000; // quedan 100 s
    expect(await gestor.token()).toBe('t0');
    expect(renovaciones).toBe(0);
    r.ms += 50_000; // quedan 50 s
    expect(await gestor.token()).toBe('t1');
    expect(renovaciones).toBe(1);
  });

  it('dos token() a la vez en la misma pestana hacen un solo POST de renovacion', async () => {
    let renovaciones = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'ADMIN', 30)),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, async () => {
        renovaciones++;
        await delay(20);
        return respuestaToken('t1');
      }),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    const [a, b] = await Promise.all([gestor.token(), gestor.token()]);
    expect([a, b]).toEqual(['t1', 't1']);
    expect(renovaciones).toBe(1);
  });

  it('dos gestores con un bloqueo compartido nunca renuevan al mismo tiempo', async () => {
    let enCurso = 0;
    let maximo = 0;
    let renovaciones = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'ADMIN', 30)),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, async () => {
        enCurso++;
        maximo = Math.max(maximo, enCurso);
        renovaciones++;
        await delay(20);
        enCurso--;
        return respuestaToken('t1');
      }),
    );
    // Cerrojo de prueba: encadena las funciones una tras otra, como Web Locks.
    let cola: Promise<unknown> = Promise.resolve();
    const bloquear = <T>(fn: () => Promise<T>): Promise<T> => {
      const resultado = cola.then(fn);
      cola = resultado.catch(() => undefined);
      return resultado;
    };
    const a = crear({ bloquear }).gestor;
    const b = crear({ bloquear }).gestor;
    await Promise.all([a.iniciar('ana', 'x'), b.iniciar('ana', 'x')]);
    await Promise.all([a.token(), b.token()]);
    expect(renovaciones).toBe(2);
    expect(maximo).toBe(1);
  });

  it('restaurar sin cookie (401) queda anonima sin aviso; con cookie queda activa', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, ({ request }) => {
        sinAuth(request);
        return HttpResponse.json({ title: 'No autorizado', status: 401 }, { status: 401 });
      }),
    );
    const sin = crear().gestor;
    await sin.restaurar();
    expect(sin.estado()).toEqual({ tipo: 'anonima' });

    servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaToken('t9')));
    const con = crear().gestor;
    await con.restaurar();
    expect(con.estado()).toEqual({ tipo: 'activa', usuario: { ...USUARIO }, terminal: null });
    expect(await con.token()).toBe('t9');
  });

  it('renovarTrasRechazo con 401 en la renovacion queda anonima con aviso y devuelve null sin reintentos', async () => {
    let renovaciones = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
        renovaciones++;
        return new HttpResponse(null, { status: 401 });
      }),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    expect(await gestor.renovarTrasRechazo('t0')).toBeNull();
    expect(renovaciones).toBe(1);
    expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Tu sesión venció; vuelve a iniciar sesión' });
  });

  it('una renovacion que llega despues de otra ya terminada no renueva de nuevo', async () => {
    let renovaciones = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
        renovaciones++;
        return respuestaToken('t1');
      }),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    expect(await gestor.renovarTrasRechazo('t0')).toBe('t1');
    expect(await gestor.renovarTrasRechazo('t0')).toBe('t1');
    expect(renovaciones).toBe(1);
  });

  it('tres llamadas de la api rechazadas con el mismo token viejo provocan una sola renovacion', async () => {
    let renovaciones = 0;
    const vistos: Array<string | null> = [];
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, async () => {
        renovaciones++;
        await delay(20);
        return respuestaToken('t1');
      }),
      http.get(`${BASE}/api/v1/ventas`, ({ request }) => {
        const auth = request.headers.get('Authorization');
        vistos.push(auth);
        return auth === 'Bearer t1' ? HttpResponse.json([]) : new HttpResponse(null, { status: 401 });
      }),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    const cliente = crearClienteApi(gestor, { base: BASE });
    const respuestas = await Promise.all([
      cliente.GET('/api/v1/ventas'),
      cliente.GET('/api/v1/ventas'),
      cliente.GET('/api/v1/ventas'),
    ]);
    expect(respuestas.map((x) => x.response.status)).toEqual([200, 200, 200]);
    expect(renovaciones).toBe(1);
    expect(vistos.filter((v) => v === 'Bearer t0')).toHaveLength(3);
    expect(vistos.filter((v) => v === 'Bearer t1')).toHaveLength(3);
  });

  it('salir renueva si el acceso vencio, llama a salir sin cuerpo y queda anonima', async () => {
    let salida: { auth: string | null; cuerpo: string } | undefined;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'ADMIN', 30)),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaToken('t1')),
      http.post(`${BASE}/api/v1/auth/salir`, async ({ request }) => {
        salida = { auth: request.headers.get('Authorization'), cuerpo: await request.text() };
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await gestor.salir();
    expect(salida).toEqual({ auth: 'Bearer t1', cuerpo: '' });
    expect(gestor.estado()).toEqual({ tipo: 'anonima' });
  });

  it('salir ante un 401 renueva y repite una vez', async () => {
    const vistos: Array<string | null> = [];
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaToken('t1')),
      http.post(`${BASE}/api/v1/auth/salir`, ({ request }) => {
        const auth = request.headers.get('Authorization');
        vistos.push(auth);
        return new HttpResponse(null, { status: auth === 'Bearer t1' ? 204 : 401 });
      }),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await gestor.salir();
    expect(vistos).toEqual(['Bearer t0', 'Bearer t1']);
    expect(gestor.estado()).toEqual({ tipo: 'anonima' });
  });

  it('salir con un aviso queda anonima y deja ese aviso', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await gestor.salir('Tu contraseña cambió. Ingresa con la nueva.');
    expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Tu contraseña cambió. Ingresa con la nueva.' });
  });

  it('salir termina anonima aunque la red falle', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/salir`, () => HttpResponse.error()),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await gestor.salir();
    expect(gestor.estado()).toEqual({ tipo: 'anonima' });
    expect(await gestor.token()).toBeNull();
  });

  it('salir con exigirServidor y la red caida lanza y la sesion sigue activa (backend 4.14)', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/salir`, () => HttpResponse.error()),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await expect(gestor.salir(undefined, { exigirServidor: true })).rejects.toThrow();
    expect(gestor.estado().tipo).toBe('activa');
    expect(await gestor.token()).toBe('t0');
  });

  it('salir con exigirServidor y un 5xx lanza y la sesion sigue activa; al reintentar con exito queda anonima', async () => {
    let fallar = true;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: fallar ? 503 : 204 })),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await expect(gestor.salir(undefined, { exigirServidor: true })).rejects.toThrow();
    expect(gestor.estado().tipo).toBe('activa');
    fallar = false;
    await gestor.salir(undefined, { exigirServidor: true });
    expect(gestor.estado()).toEqual({ tipo: 'anonima' });
  });

  it('salir con exigirServidor y un 204 queda anonima', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await gestor.salir('Aviso', { exigirServidor: true });
    expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Aviso' });
  });

  it('M4: con exigirServidor un 429 (u otro 4xx que no sea 401) lanza y la sesion sigue activa', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 429 })),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await expect(gestor.salir(undefined, { exigirServidor: true })).rejects.toThrow();
    expect(gestor.estado().tipo).toBe('activa');
  });

  it('M4: con exigirServidor un 401 cuya renovacion falla por la red lanza y la sesion sigue activa', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 401 })),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => HttpResponse.error()),
    );
    const { gestor } = crear();
    await gestor.iniciar('ana', 'x');
    await expect(gestor.salir(undefined, { exigirServidor: true })).rejects.toThrow();
    expect(gestor.estado().tipo).toBe('activa');
  });

  it('un rol fuera de rolesPermitidos cierra la sesion y deja el aviso', async () => {
    let salidas = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'OPERADOR')),
      http.post(`${BASE}/api/v1/auth/salir`, () => {
        salidas++;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const { gestor } = crear();
    await gestor.iniciar('pepe', 'x');
    expect(salidas).toBe(1);
    expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Los operadores entran desde una terminal de playa' });
  });

  it('restaurar con un rol no permitido tambien cierra la sesion con aviso', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaToken('t0', 'OPERADOR')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    const { gestor } = crear();
    await gestor.restaurar();
    expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Los operadores entran desde una terminal de playa' });
  });

  it('sin rolesPermitidos acepta cualquier rol', async () => {
    servidor.use(http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'OPERADOR')));
    const gestor = crearGestorDeSesion({ base: BASE });
    await gestor.iniciar('pepe', 'x');
    expect(gestor.estado().tipo).toBe('activa');
  });

  it('suscribir avisa de los cambios y permite darse de baja', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    const { gestor } = crear();
    let avisos = 0;
    const baja = gestor.suscribir(() => avisos++);
    await gestor.iniciar('ana', 'x');
    expect(avisos).toBe(1);
    baja();
    await gestor.salir();
    expect(gestor.estado().tipo).toBe('anonima');
    expect(avisos).toBe(1);
  });

  describe('una sesion cerrada no se renueva ni revive', () => {
    const contarRenovaciones = () => {
      const c = { n: 0 };
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
          c.n++;
          return respuestaToken('t1');
        }),
      );
      return c;
    };

    it('tras un salir con la red caida, un 401 tardio no renueva', async () => {
      servidor.use(
        http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
        http.post(`${BASE}/api/v1/auth/salir`, () => HttpResponse.error()),
      );
      const { gestor } = crear();
      await gestor.iniciar('ana', 'x');
      await gestor.salir();
      const c = contarRenovaciones();
      expect(await gestor.renovarTrasRechazo('t0')).toBeNull();
      expect(c.n).toBe(0);
      expect(await gestor.token()).toBeNull();
    });

    it('tras rechazar a un operador, un 401 tardio no renueva', async () => {
      servidor.use(
        http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'OPERADOR')),
        http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
      );
      const { gestor } = crear();
      await gestor.iniciar('pepe', 'x');
      const c = contarRenovaciones();
      expect(await gestor.renovarTrasRechazo('t0')).toBeNull();
      expect(c.n).toBe(0);
      expect(await gestor.token()).toBeNull();
    });

    it('tras un 401 en la renovacion, otro rechazo no repite la renovacion ni cambia el aviso', async () => {
      let renovaciones = 0;
      servidor.use(
        http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
        http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
          renovaciones++;
          return new HttpResponse(null, { status: 401 });
        }),
      );
      const { gestor } = crear();
      await gestor.iniciar('ana', 'x');
      await gestor.renovarTrasRechazo('t0');
      expect(await gestor.renovarTrasRechazo('t0')).toBeNull();
      expect(renovaciones).toBe(1);
      expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Tu sesión venció; vuelve a iniciar sesión' });
    });

    it('una renovacion en vuelo que termina despues de salir se descarta', async () => {
      let renovaciones = 0;
      servidor.use(
        http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0')),
        http.post(`${BASE}/api/v1/auth/renovar-sesion`, async () => {
          renovaciones++;
          await delay(40);
          return respuestaToken('t1');
        }),
        http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
      );
      const { gestor } = crear();
      await gestor.iniciar('ana', 'x');
      const enVuelo = gestor.renovarTrasRechazo('t0');
      await delay(10);
      await gestor.salir();
      await enVuelo;
      expect(renovaciones).toBe(1);
      expect(gestor.estado()).toEqual({ tipo: 'anonima' });
      expect(await gestor.token()).toBeNull();
    });
  });
});

describe('gestor de sesion en la terminal (PIN y espera de aprobacion)', () => {
  const OPERADOR = { id: 7, username: 'rosa', nombre: 'Rosa Paz', rol: 'OPERADOR', activo: true };
  const TERMINAL = {
    id: 3,
    codigo: 'T-03',
    nombre: 'Tablet isla 3',
    estacionId: 1,
    estacionCodigo: 'E01',
    estacionNombre: 'Principal',
    islaId: 3,
    islaCodigo: 'I-03',
    sesionId: 55,
  };
  const respuestaDeOperador = (token: string, estado: 'ACTIVA' | 'PENDIENTE') =>
    HttpResponse.json({
      token,
      tipo: 'Bearer',
      expiraEnSegundos: estado === 'PENDIENTE' ? 28_800 : 900,
      usuario: OPERADOR,
      terminal: { ...TERMINAL, estado },
    });
  const AVISO_TERMINAL = 'Esta terminal es solo para operadores; el administrador entra desde el panel';

  function crearTerminal() {
    return crear({ rolesPermitidos: ['OPERADOR'], avisoRolNoPermitido: AVISO_TERMINAL });
  }

  it('un PIN aprobado de entrada deja la sesion activa con los datos de la terminal', async () => {
    let cuerpo: unknown;
    let cliente: string | null = null;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, async ({ request }) => {
        cuerpo = await request.json();
        cliente = request.headers.get('X-Grifo-Cliente');
        sinAuth(request);
        return respuestaDeOperador('p0', 'ACTIVA');
      }),
    );
    const { gestor } = crearTerminal();
    await gestor.iniciarConPin(7, '2580');
    expect(cuerpo).toEqual({ usuarioId: 7, pin: '2580' });
    expect(cliente).toBe('navegador');
    expect(gestor.estado()).toEqual({
      tipo: 'activa',
      usuario: OPERADOR,
      terminal: { ...TERMINAL, estado: 'ACTIVA' },
    });
    expect(await gestor.token()).toBe('p0');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('un PIN pendiente deja el estado pendiente y no pide renovar-sesion ni guarda el token', async () => {
    let renovaciones = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () => respuestaDeOperador('pend', 'PENDIENTE')),
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
        renovaciones++;
        return respuestaToken('no');
      }),
    );
    const { gestor } = crearTerminal();
    await gestor.iniciarConPin(7, '2580');
    expect(gestor.estado()).toEqual({
      tipo: 'pendiente',
      usuario: OPERADOR,
      terminal: { ...TERMINAL, estado: 'PENDIENTE' },
    });
    expect(await gestor.token()).toBe('pend');
    expect(renovaciones).toBe(0);
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('un PIN rechazado lanza ErrorDeApi con el mensaje de la API y no cambia el estado', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () =>
        HttpResponse.json({ title: 'No autorizado', status: 401, detail: 'PIN incorrecto; te quedan 4 intentos' }, { status: 401 }),
      ),
    );
    const { gestor } = crearTerminal();
    const error = await gestor.iniciarConPin(7, '0000').catch((e: unknown) => e);
    expect(error).toMatchObject({ estado: 401, detalle: 'PIN incorrecto; te quedan 4 intentos' });
    expect(gestor.estado()).toEqual({ tipo: 'cargando' });
  });

  it('iniciar con desdeTerminal manda la marca; sin opciones el cuerpo no cambia', async () => {
    const cuerpos: unknown[] = [];
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, async ({ request }) => {
        cuerpos.push(await request.json());
        return respuestaDeOperador('c0', 'PENDIENTE');
      }),
    );
    const { gestor } = crearTerminal();
    await gestor.iniciar('rosa', 'clave', { desdeTerminal: true });
    expect(cuerpos).toEqual([{ username: 'rosa', password: 'clave', desdeTerminal: true }]);
    expect(gestor.estado().tipo).toBe('pendiente');
  });

  it('un administrador que entra por la terminal se cierra con el aviso de la terminal', async () => {
    let salidas = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'ADMIN')),
      http.post(`${BASE}/api/v1/auth/salir`, () => {
        salidas++;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const { gestor } = crearTerminal();
    await gestor.iniciar('ana', 'x', { desdeTerminal: true });
    expect(salidas).toBe(1);
    expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: AVISO_TERMINAL });
  });

  describe('confirmarAprobacion', () => {
    async function pendiente() {
      servidor.use(http.post(`${BASE}/api/v1/auth/login-pin`, () => respuestaDeOperador('pend', 'PENDIENTE')));
      const creado = crearTerminal();
      await creado.gestor.iniciarConPin(7, '2580');
      return creado;
    }

    it('200 pasa a activa con el token de trabajo y la terminal', async () => {
      let autorizacion: string | null = null;
      let cliente: string | null = null;
      const { gestor } = await pendiente();
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar`, ({ request }) => {
          autorizacion = request.headers.get('Authorization');
          cliente = request.headers.get('X-Grifo-Cliente');
          return respuestaDeOperador('trabajo', 'ACTIVA');
        }),
      );
      expect(await gestor.confirmarAprobacion()).toBe('aprobada');
      expect(autorizacion).toBe('Bearer pend');
      expect(cliente).toBe('navegador');
      expect(gestor.estado()).toEqual({ tipo: 'activa', usuario: OPERADOR, terminal: { ...TERMINAL, estado: 'ACTIVA' } });
      expect(await gestor.token()).toBe('trabajo');
    });

    it('422 sigue esperando y conserva el token pendiente', async () => {
      const { gestor } = await pendiente();
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar`, () =>
          HttpResponse.json({ title: 'Regla de negocio', status: 422, detail: 'Tu ingreso aún espera la aprobación del administrador' }, { status: 422 }),
        ),
      );
      expect(await gestor.confirmarAprobacion()).toBe('esperando');
      expect(gestor.estado().tipo).toBe('pendiente');
      expect(await gestor.token()).toBe('pend');
    });

    it('403 sale con el token pendiente y deja anonima con el motivo de la API', async () => {
      const { gestor } = await pendiente();
      let salio: string | null = null;
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar`, () =>
          HttpResponse.json({ title: 'Acceso denegado', status: 403, detail: 'El administrador rechazó tu ingreso: no estás programado' }, { status: 403 }),
        ),
        http.post(`${BASE}/api/v1/auth/salir`, ({ request }) => {
          salio = request.headers.get('Authorization');
          return new HttpResponse(null, { status: 204 });
        }),
      );
      expect(await gestor.confirmarAprobacion()).toBe('rechazada');
      expect(salio).toBe('Bearer pend');
      expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'El administrador rechazó tu ingreso: no estás programado' });
      expect(await gestor.token()).toBeNull();
    });

    it('409 sale y deja anonima con el aviso de que ya se confirmó en otra pantalla', async () => {
      const { gestor } = await pendiente();
      let salidas = 0;
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar`, () => HttpResponse.json({ title: 'Conflicto', status: 409 }, { status: 409 })),
        http.post(`${BASE}/api/v1/auth/salir`, () => {
          salidas++;
          return new HttpResponse(null, { status: 204 });
        }),
      );
      expect(await gestor.confirmarAprobacion()).toBe('rechazada');
      expect(salidas).toBe(1);
      expect(gestor.estado()).toEqual({
        tipo: 'anonima',
        aviso: 'Tu ingreso ya se confirmó en otra pantalla; vuelve a ingresar con tu PIN',
      });
    });

    it('M4: un aviso que llega con una consulta en vuelo provoca una consulta más y no hereda la respuesta vieja', async () => {
      const { gestor } = await pendiente();
      let consultas = 0;
      let soltar: () => void = () => undefined;
      const puerta = new Promise<void>((listo) => {
        soltar = listo;
      });
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar`, async () => {
          consultas += 1;
          if (consultas === 1) {
            // La consulta del respaldo salió antes de la aprobación: responde «esperando» tarde.
            await puerta;
            return HttpResponse.json({ title: 'Regla de negocio', status: 422, detail: 'Aún espera' }, { status: 422 });
          }
          return respuestaDeOperador('trabajo', 'ACTIVA');
        }),
      );
      const primera = gestor.confirmarAprobacion();
      await vi.waitFor(() => expect(consultas).toBe(1));
      const delAviso = gestor.confirmarAprobacion(); // llega «aprobada» mientras la primera vuela
      soltar();
      expect(await primera).toBe('aprobada');
      expect(await delAviso).toBe('aprobada');
      expect(consultas).toBe(2);
      expect(gestor.estado().tipo).toBe('activa');
    });

    it('dos avisos juntos con una aprobación de entrada hacen una sola consulta (la segunda daría 409)', async () => {
      const { gestor } = await pendiente();
      let consultas = 0;
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar`, () => {
          consultas += 1;
          return respuestaDeOperador('trabajo', 'ACTIVA');
        }),
      );
      const resultados = await Promise.all([gestor.confirmarAprobacion(), gestor.confirmarAprobacion()]);
      expect(resultados).toEqual(['aprobada', 'aprobada']);
      expect(consultas).toBe(1);
    });

    it('M5: un 401 usa el motivo de la API; sin motivo, «Tu sesión venció»', async () => {
      const { gestor } = await pendiente();
      servidor.use(
        http.post(`${BASE}/api/v1/auth/renovar`, () =>
          HttpResponse.json({ title: 'No autenticado', status: 401, detail: 'Tu cuenta está desactivada; pide ayuda al administrador' }, { status: 401 }),
        ),
      );
      expect(await gestor.confirmarAprobacion()).toBe('rechazada');
      expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Tu cuenta está desactivada; pide ayuda al administrador' });

      const otra = await pendiente();
      servidor.use(http.post(`${BASE}/api/v1/auth/renovar`, () => new HttpResponse(null, { status: 401 })));
      expect(await otra.gestor.confirmarAprobacion()).toBe('rechazada');
      expect(otra.gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Tu sesión venció; vuelve a iniciar sesión' });
    });

    it('un fallo de red sigue esperando', async () => {
      const { gestor } = await pendiente();
      servidor.use(http.post(`${BASE}/api/v1/auth/renovar`, () => HttpResponse.error()));
      expect(await gestor.confirmarAprobacion()).toBe('esperando');
      expect(gestor.estado().tipo).toBe('pendiente');
    });

    it('sin sesion pendiente no pide nada y responde rechazada', async () => {
      const { gestor } = crearTerminal();
      expect(await gestor.confirmarAprobacion()).toBe('rechazada');
    });
  });

  it('salir desde pendiente envia el token pendiente a /auth/salir y queda anonima', async () => {
    let autorizacion: string | null = null;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () => respuestaDeOperador('pend', 'PENDIENTE')),
      http.post(`${BASE}/api/v1/auth/salir`, ({ request }) => {
        autorizacion = request.headers.get('Authorization');
        return new HttpResponse(null, { status: 204 });
      }),
    );
    const { gestor } = crearTerminal();
    await gestor.iniciarConPin(7, '2580');
    await gestor.salir();
    expect(autorizacion).toBe('Bearer pend');
    expect(gestor.estado()).toEqual({ tipo: 'anonima' });
  });

  it('el aviso de rol no permitido del panel sigue siendo el de siempre', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaToken('t0', 'OPERADOR')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    const { gestor } = crear();
    await gestor.iniciar('pepe', 'x');
    expect(gestor.estado()).toEqual({ tipo: 'anonima', aviso: 'Los operadores entran desde una terminal de playa' });
  });
});

describe('restaurar con reintentarRestauracion (terminal, I1)', () => {
  afterEach(() => vi.useRealTimers());

  it('sin la opcion, un fallo de red al restaurar deja la sesion anonima (el panel no cambia)', async () => {
    servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => HttpResponse.error()));
    const { gestor } = crear();
    await gestor.restaurar();
    expect(gestor.estado()).toEqual({ tipo: 'anonima' });
  });

  it('con la opcion, red caida o 5xx dejan «sin-conexion» y no «anonima»', async () => {
    for (const falla of [() => HttpResponse.error(), () => new HttpResponse(null, { status: 503 })]) {
      servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, falla));
      const { gestor } = crear({ reintentarRestauracion: true });
      await gestor.restaurar();
      expect(gestor.estado()).toEqual({ tipo: 'sin-conexion' });
      await gestor.salir();
    }
  });

  it('con la opcion, un 401 o un 403 si van a «anonima»', async () => {
    for (const estado of [401, 403]) {
      servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => new HttpResponse(null, { status: estado })));
      const { gestor } = crear({ reintentarRestauracion: true });
      await gestor.restaurar();
      expect(gestor.estado()).toEqual({ tipo: 'anonima' });
    }
  });

  it('reintenta con esperas de 2, 4, 8, 16 y 30 s y termina «activa» sin que nadie teclee el PIN', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let intentos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
        intentos += 1;
        return intentos < 4 ? HttpResponse.error() : respuestaToken('t1', 'OPERADOR');
      }),
    );
    const { gestor } = crear({ reintentarRestauracion: true, rolesPermitidos: ['OPERADOR'] });
    await gestor.restaurar();
    expect(intentos).toBe(1);
    await vi.advanceTimersByTimeAsync(1_900);
    expect(intentos).toBe(1);
    await vi.advanceTimersByTimeAsync(200); // 2 s
    expect(intentos).toBe(2);
    await vi.advanceTimersByTimeAsync(4_100); // +4 s
    expect(intentos).toBe(3);
    await vi.advanceTimersByTimeAsync(8_100); // +8 s
    await vi.waitFor(() => expect(gestor.estado().tipo).toBe('activa'));
    expect(intentos).toBe(4);
  });

  it('dos restauraciones a la vez (boton y evento online) son una sola: la espera siguiente sigue en 2 y 4 s', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let intentos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
        intentos += 1;
        return HttpResponse.error();
      }),
    );
    const { gestor } = crear({ reintentarRestauracion: true, rolesPermitidos: ['OPERADOR'] });
    await Promise.all([gestor.restaurar(), gestor.restaurar()]);
    expect(intentos).toBe(1);
    await vi.advanceTimersByTimeAsync(2_100); // 2 s
    expect(intentos).toBe(2);
    await vi.advanceTimersByTimeAsync(4_100); // +4 s, no +8 s
    expect(intentos).toBe(3);
    await gestor.salir();
  });

  it('al volver la red (evento online) reintenta de inmediato', async () => {
    let intentos = 0;
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => {
        intentos += 1;
        return intentos < 2 ? HttpResponse.error() : respuestaToken('t1', 'OPERADOR');
      }),
    );
    const { gestor } = crear({ reintentarRestauracion: true, rolesPermitidos: ['OPERADOR'] });
    await gestor.restaurar();
    expect(gestor.estado().tipo).toBe('sin-conexion');
    window.dispatchEvent(new Event('online'));
    await vi.waitFor(() => expect(gestor.estado().tipo).toBe('activa'));
  });

  it('restaurar de nuevo (el boton «Reintentar») intenta ya, y un 401 en el reintento deja «anonima»', async () => {
    let respuesta: () => Response = () => HttpResponse.error();
    servidor.use(http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuesta()));
    const { gestor } = crear({ reintentarRestauracion: true });
    await gestor.restaurar();
    expect(gestor.estado().tipo).toBe('sin-conexion');
    respuesta = () => new HttpResponse(null, { status: 401 });
    await gestor.restaurar();
    expect(gestor.estado()).toEqual({ tipo: 'anonima' });
  });
});
