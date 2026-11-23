import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BASE, catalogoDeEstaciones, estacionesVacias, montar, respuestaDeToken } from '../../pruebas/arbol';
import { fingirPantalla } from '../../pruebas/pantalla';
import { servidor } from '../../pruebas/preparar';

const TRABAJADORES = [
  { id: 7, dni: '40111222', nombreCompleto: 'Luis Pérez', activo: true, username: 'lperez' },
  { id: 8, dni: '40333444', nombreCompleto: 'Rosa Díaz', activo: false },
  { id: 10, dni: '40777888', nombreCompleto: 'Marta Ríos', activo: true },
];
const CUENTA = { id: 20, username: 'lperez', email: 'luis@grifo.pe', rol: 'OPERADOR', activo: true, trabajadorId: 7, trabajador: 'Luis Pérez', tienePin: false };

type Envio = { metodo: string; ruta: string; cuerpo: unknown };

function preparar(rol = 'ADMIN', cuenta: Record<string, unknown> = CUENTA) {
  const envios: Envio[] = [];
  estacionesVacias();
  catalogoDeEstaciones();
  servidor.use(
    http.post(`${BASE}/api/v1/auth/renovar-sesion`, () => respuestaDeToken(rol)),
    http.post(`${BASE}/api/v1/auth/eventos/ticket`, () => new HttpResponse(null, { status: 503 })),
    http.get(`${BASE}/api/v1/trabajadores`, () => HttpResponse.json(TRABAJADORES)),
    http.get(`${BASE}/api/v1/usuarios`, () => HttpResponse.json([])),
    http.get(`${BASE}/api/v1/usuarios/20`, () => HttpResponse.json(cuenta)),
    http.get(`${BASE}/api/v1/personal/resumen`, () => HttpResponse.json([])),
  );
  return envios;
}

function aceptar(envios: Envio[], ruta: string, respuesta: () => Response, metodo: 'put' | 'post' = 'post') {
  servidor.use(
    http[metodo](`${BASE}/api/v1${ruta}`, async ({ request }) => {
      envios.push({ metodo: metodo.toUpperCase(), ruta, cuerpo: await request.json().catch(() => null) });
      return respuesta();
    }),
  );
}

describe('Formulario de cuenta de acceso', () => {
  beforeEach(() => fingirPantalla(true));
  afterEach(() => vi.unstubAllGlobals());

  it('crea una cuenta con el trabajador de la lista (solo activos) y un 409 «usuario duplicado» va en «Usuario»', async () => {
    const envios = preparar();
    aceptar(envios, '/usuarios', () =>
      HttpResponse.json({ title: 'Usuario duplicado', status: 409, detail: 'Ya existe un usuario con el nombre mperez' }, { status: 409 }),
    );
    montar('/personal/cuentas/nueva');
    const usuario = userEvent.setup();
    await screen.findByRole('heading', { name: 'Nueva cuenta de acceso' });
    const selector = await screen.findByLabelText('Trabajador');
    await waitFor(() => expect(within(selector).getAllByRole('option')).toHaveLength(3));
    const opciones = within(selector).getAllByRole('option').map((o) => o.textContent);
    expect(opciones).toEqual(['— Sin trabajador —', 'Luis Pérez · DNI 40111222 (cuenta lperez)', 'Marta Ríos · DNI 40777888']);
    await usuario.type(screen.getByLabelText('Usuario'), 'mperez');
    await usuario.type(screen.getByLabelText('Contraseña inicial'), 'clave-segura-1');
    await usuario.selectOptions(screen.getByLabelText('Trabajador'), '10');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(screen.getByLabelText('Usuario')).toHaveAccessibleDescription('Ya existe un usuario con el nombre mperez'));
    expect(envios[0]).toEqual({ metodo: 'POST', ruta: '/usuarios', cuerpo: { username: 'mperez', password: 'clave-segura-1', rol: 'OPERADOR', trabajadorId: 10 } });
    // La contraseña inicial se vacía al enviar y no queda en el almacenamiento del navegador.
    expect(screen.getByLabelText('Contraseña inicial')).toHaveValue('');
    expect(JSON.stringify({ ...localStorage, ...sessionStorage })).not.toContain('clave-segura-1');
  });

  it('valida usuario y contraseña antes de enviar y, con éxito, vuelve a la lista con aviso', async () => {
    const envios = preparar();
    aceptar(envios, '/usuarios', () => HttpResponse.json({ ...CUENTA, id: 30, username: 'mperez' }, { status: 201 }));
    const enrutador = montar('/personal/cuentas/nueva');
    const usuario = userEvent.setup();
    await usuario.type(await screen.findByLabelText('Usuario'), 'a!');
    await usuario.type(screen.getByLabelText('Contraseña inicial'), 'corta');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    expect(await screen.findByText('Usa letras, números, punto o guion (3 a 40).')).toBeInTheDocument();
    expect(screen.getByText('La contraseña debe tener entre 8 y 72 caracteres.')).toBeInTheDocument();
    expect(envios).toEqual([]);
    await usuario.clear(screen.getByLabelText('Usuario'));
    await usuario.type(screen.getByLabelText('Usuario'), 'mperez');
    await usuario.clear(screen.getByLabelText('Contraseña inicial'));
    await usuario.type(screen.getByLabelText('Contraseña inicial'), 'clave-segura-1');
    await usuario.selectOptions(screen.getByLabelText('Rol'), 'DUENO');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]!.cuerpo).toEqual({ username: 'mperez', password: 'clave-segura-1', rol: 'DUENO' });
    expect(await screen.findByText('Cuenta mperez guardada.')).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/personal');
  });

  it('edita rol, trabajador y estado; sin usuario ni contraseña inicial', async () => {
    const envios = preparar();
    aceptar(envios, '/usuarios/20', () => HttpResponse.json(CUENTA), 'put');
    montar('/personal/cuentas/20');
    const usuario = userEvent.setup();
    expect(await screen.findByRole('heading', { name: 'Cuenta lperez' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Usuario')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Contraseña inicial')).not.toBeInTheDocument();
    await waitFor(() => expect(screen.getByLabelText('Trabajador')).toHaveValue('7'));
    expect(screen.getByLabelText('Correo')).toHaveValue('luis@grifo.pe');
    await usuario.click(screen.getByRole('checkbox', { name: 'Activo' }));
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({ metodo: 'PUT', ruta: '/usuarios/20', cuerpo: { email: 'luis@grifo.pe', rol: 'OPERADOR', trabajadorId: 7, activo: false } });
  });

  it('«Restablecer contraseña» envía password, vacía el campo y no deja nada en el navegador', async () => {
    const envios = preparar();
    aceptar(envios, '/usuarios/20/clave', () => new HttpResponse(null, { status: 204 }));
    montar('/personal/cuentas/20');
    const usuario = userEvent.setup();
    const tarjeta = within(await screen.findByRole('region', { name: 'Restablecer contraseña' }));
    const campo = tarjeta.getByLabelText('Contraseña nueva');
    expect(campo).toHaveAttribute('type', 'password');
    await usuario.type(campo, 'corta');
    await usuario.click(tarjeta.getByRole('button', { name: 'Restablecer' }));
    expect(await tarjeta.findByText('La contraseña debe tener entre 8 y 72 caracteres.')).toBeInTheDocument();
    expect(envios).toEqual([]);
    await usuario.clear(campo);
    await usuario.type(campo, 'nueva-clave-9');
    await usuario.click(tarjeta.getByRole('button', { name: 'Restablecer' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({ metodo: 'POST', ruta: '/usuarios/20/clave', cuerpo: { password: 'nueva-clave-9' } });
    expect(await screen.findByText('Contraseña restablecida. Entrégasela a la persona para que la cambie.')).toBeInTheDocument();
    expect(campo).toHaveValue('');
    expect(JSON.stringify({ ...localStorage, ...sessionStorage })).not.toContain('nueva-clave-9');
  });

  it.each(['12a4', '123', '1234567'])('el PIN «%s» se rechaza antes de enviar', async (pin) => {
    const envios = preparar();
    aceptar(envios, '/usuarios/20/pin', () => new HttpResponse(null, { status: 204 }));
    montar('/personal/cuentas/20');
    const usuario = userEvent.setup();
    const tarjeta = within(await screen.findByRole('region', { name: 'PIN de la terminal' }));
    await usuario.type(tarjeta.getByLabelText('PIN nuevo (4 a 6 dígitos)'), pin);
    await usuario.click(tarjeta.getByRole('button', { name: 'Asignar PIN' }));
    expect(await tarjeta.findByText('El PIN tiene de 4 a 6 dígitos.')).toBeInTheDocument();
    expect(envios).toEqual([]);
  });

  it('un PIN válido se envía como pin, se vacía y se avisa; el rechazo de la API se muestra', async () => {
    const envios = preparar();
    aceptar(envios, '/usuarios/20/pin', () => new HttpResponse(null, { status: 204 }));
    montar('/personal/cuentas/20');
    const usuario = userEvent.setup();
    const tarjeta = within(await screen.findByRole('region', { name: 'PIN de la terminal' }));
    expect(tarjeta.getByText(/Sin PIN: solo puede entrar con usuario y contraseña/)).toBeInTheDocument();
    const campo = tarjeta.getByLabelText('PIN nuevo (4 a 6 dígitos)');
    expect(campo).toHaveAttribute('inputmode', 'numeric');
    await usuario.type(campo, '4821');
    await usuario.click(tarjeta.getByRole('button', { name: 'Asignar PIN' }));
    await waitFor(() => expect(envios).toHaveLength(1));
    expect(envios[0]).toEqual({ metodo: 'POST', ruta: '/usuarios/20/pin', cuerpo: { pin: '4821' } });
    expect(await screen.findByText('PIN asignado. El operador ya puede entrar a la terminal tocando su nombre.')).toBeInTheDocument();
    expect(campo).toHaveValue('');

    servidor.use(http.post(`${BASE}/api/v1/usuarios/20/pin`, () => HttpResponse.json({ title: 'Operación no permitida', status: 422, detail: 'Ese PIN es demasiado obvio' }, { status: 422 })));
    await usuario.type(campo, '1111');
    await usuario.click(tarjeta.getByRole('button', { name: 'Asignar PIN' }));
    expect(await screen.findByText('Ese PIN es demasiado obvio')).toBeInTheDocument();
    expect(campo).toHaveValue('');
  });

  it('el PIN solo existe para operadores y dice si ya tiene uno', async () => {
    preparar('ADMIN', { ...CUENTA, id: 20, rol: 'ADMIN', trabajadorId: undefined, trabajador: undefined });
    montar('/personal/cuentas/20');
    await screen.findByRole('region', { name: 'Restablecer contraseña' });
    expect(screen.queryByRole('region', { name: 'PIN de la terminal' })).not.toBeInTheDocument();
  });

  it('con PIN, la ayuda dice que uno nuevo reemplaza al anterior', async () => {
    preparar('ADMIN', { ...CUENTA, tienePin: true });
    montar('/personal/cuentas/20');
    expect(await screen.findByText(/Tiene PIN\. Asignar uno nuevo reemplaza el anterior y quita el bloqueo\./)).toBeInTheDocument();
  });

  it('el DUENO no ve el formulario', async () => {
    preparar('DUENO');
    montar('/personal/cuentas/nueva');
    expect(await screen.findByText('Solo el administrador puede gestionar las cuentas de acceso.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Guardar' })).not.toBeInTheDocument();
  });

  it('con ?trabajador=10 llega con ese trabajador y el rol OPERADOR elegidos', async () => {
    preparar();
    montar('/personal/cuentas/nueva?trabajador=10&volver=/programacion');
    const selector = await screen.findByLabelText('Trabajador');
    await waitFor(() => expect(selector).toHaveValue('10'));
    expect(screen.getByLabelText('Rol')).toHaveValue('OPERADOR');
  });

  it('al guardar con volver interno navega ahí; un volver externo se ignora', async () => {
    const envios = preparar();
    aceptar(envios, '/usuarios', () => HttpResponse.json({ ...CUENTA, id: 30, username: 'mperez' }, { status: 201 }));
    const usuario = userEvent.setup();
    const enrutador = montar('/personal/cuentas/nueva?volver=/programacion?semana=2026-11-23');
    await usuario.type(await screen.findByLabelText('Usuario'), 'mperez');
    await usuario.type(screen.getByLabelText('Contraseña inicial'), 'clave-segura-1');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/programacion'));
    expect(enrutador.state.location.search).toBe('?semana=2026-11-23');
  });

  it.each(['https://otro.sitio', '//otro'])('con volver=%s guarda y vuelve a Personal', async (externo) => {
    const envios = preparar();
    aceptar(envios, '/usuarios', () => HttpResponse.json({ ...CUENTA, id: 30, username: 'mperez' }, { status: 201 }));
    const usuario = userEvent.setup();
    const enrutador = montar(`/personal/cuentas/nueva?volver=${encodeURIComponent(externo)}`);
    await usuario.type(await screen.findByLabelText('Usuario'), 'mperez');
    await usuario.type(screen.getByLabelText('Contraseña inicial'), 'clave-segura-1');
    await usuario.click(screen.getByRole('button', { name: 'Guardar' }));
    await waitFor(() => expect(enrutador.state.location.pathname).toBe('/personal'));
  });

  it('«Cancelar» con volver interno lleva ahí', async () => {
    preparar();
    montar('/personal/cuentas/nueva?volver=/programacion');
    expect(await screen.findByRole('link', { name: 'Cancelar' })).toHaveAttribute('href', '/programacion');
  });
});
