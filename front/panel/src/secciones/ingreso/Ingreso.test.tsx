import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { destinoSeguro } from '../../componentes/destinoSeguro';
import { BASE, montar, respuestaDeToken, sinSesion } from '../../pruebas/arbol';
import { servidor } from '../../pruebas/preparar';

function problema(estado: number, detalle: string) {
  return HttpResponse.json({ title: 'Error', detail: detalle, status: estado }, { status: estado });
}

async function ingresar(usuario: string, clave: string) {
  const u = userEvent.setup();
  const campo = await screen.findByLabelText('Usuario');
  // El campo existe mientras se restaura la sesión pero deshabilitado: hay que esperar a que se habilite.
  await waitFor(() => expect(campo).toBeEnabled());
  await u.type(campo, usuario);
  await u.type(screen.getByLabelText('Contraseña'), clave);
  await u.click(screen.getByRole('button', { name: 'Ingresar' }));
}

describe('Ingreso', () => {
  it('muestra GRIFO y el formulario con sus autocomplete', async () => {
    sinSesion();
    montar('/ingreso');
    expect(await screen.findByRole('heading', { level: 1, name: 'GRIFO' })).toBeInTheDocument();
    expect(screen.getByLabelText('Usuario')).toHaveAttribute('autocomplete', 'username');
    const clave = screen.getByLabelText('Contraseña');
    expect(clave).toHaveAttribute('autocomplete', 'current-password');
    expect(clave).toHaveAttribute('type', 'password');
  });

  it('mientras restaura la sesión el formulario está deshabilitado', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, async () => {
        await new Promise((r) => setTimeout(r, 50));
        return new HttpResponse(null, { status: 401 });
      }),
    );
    montar('/ingreso');
    expect(await screen.findByLabelText('Usuario')).toBeDisabled();
    await waitFor(() => expect(screen.getByLabelText('Usuario')).toBeEnabled());
  });

  it('con credenciales correctas entra al Resumen', async () => {
    sinSesion();
    servidor.use(http.post(`${BASE}/api/v1/auth/login`, () => respuestaDeToken()));
    montar('/ingreso');
    await ingresar('ana', 'secreta');
    expect(await screen.findByRole('heading', { level: 1, name: 'Resumen' })).toBeInTheDocument();
  });

  it('401: muestra el mensaje de la API en un alert y lleva el foco al usuario', async () => {
    sinSesion();
    servidor.use(http.post(`${BASE}/api/v1/auth/login`, () => problema(401, 'Usuario o contraseña incorrectos')));
    montar('/ingreso');
    await ingresar('ana', 'mala');
    expect(await screen.findByRole('alert')).toHaveTextContent('Usuario o contraseña incorrectos');
    expect(screen.getByLabelText('Usuario')).toHaveAttribute('aria-invalid', 'true');
    await waitFor(() => expect(screen.getByLabelText('Usuario')).toHaveFocus());
  });

  it('429: muestra el mensaje de bloqueo', async () => {
    sinSesion();
    servidor.use(http.post(`${BASE}/api/v1/auth/login`, () => problema(429, 'Demasiados intentos; espera 5 minutos')));
    montar('/ingreso');
    await ingresar('ana', 'mala');
    expect(await screen.findByRole('alert')).toHaveTextContent('Demasiados intentos; espera 5 minutos');
  });

  it('403 del canal: muestra su mensaje', async () => {
    sinSesion();
    servidor.use(http.post(`${BASE}/api/v1/auth/login`, () => problema(403, 'Este canal no está permitido')));
    montar('/ingreso');
    await ingresar('ana', 'secreta');
    expect(await screen.findByRole('alert')).toHaveTextContent('Este canal no está permitido');
  });

  it('un operador se queda en el ingreso con el aviso y sin sesión', async () => {
    sinSesion();
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login`, () => respuestaDeToken('OPERADOR')),
      http.post(`${BASE}/api/v1/auth/salir`, () => new HttpResponse(null, { status: 204 })),
    );
    montar('/ingreso');
    await ingresar('luis', 'secreta');
    expect(await screen.findByText('Los operadores entran desde una terminal de playa')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Ingresar' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Resumen' })).not.toBeInTheDocument();
  });

  it('sin sesión, /comprobantes lleva al ingreso y tras entrar vuelve a /comprobantes', async () => {
    sinSesion();
    servidor.use(http.post(`${BASE}/api/v1/auth/login`, () => respuestaDeToken()));
    const enrutador = montar('/comprobantes?estado=PENDIENTE');
    await screen.findByLabelText('Usuario');
    expect(enrutador.state.location.pathname).toBe('/ingreso');
    expect(enrutador.state.location.search).toBe('?siguiente=%2Fcomprobantes%3Festado%3DPENDIENTE');
    await ingresar('ana', 'secreta');
    expect(await screen.findByRole('heading', { level: 1, name: 'Comprobantes' })).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/comprobantes');
    expect(enrutador.state.location.search).toBe('?estado=PENDIENTE');
  });

  it('ignora un destino externo en siguiente', async () => {
    sinSesion();
    servidor.use(http.post(`${BASE}/api/v1/auth/login`, () => respuestaDeToken()));
    const enrutador = montar('/ingreso?siguiente=//malo.example');
    await ingresar('ana', 'secreta');
    expect(await screen.findByRole('heading', { level: 1, name: 'Resumen' })).toBeInTheDocument();
    expect(enrutador.state.location.pathname).toBe('/');
  });

  it.each(['/\\evil.com', '/\t/evil.com', '//evil.com', 'https://evil.com', '/a://b', 'evil', '/.//evil.com', '/a/..//evil.com', '/%2e//evil.com'])(
    'destinoSeguro rechaza %j',
    (valor) => {
      expect(destinoSeguro(valor)).toBe('/');
    },
  );

  it('destinoSeguro conserva rutas internas y deja %5C como texto de la ruta', () => {
    expect(destinoSeguro('/comprobantes?estado=PENDIENTE#x')).toBe('/comprobantes?estado=PENDIENTE#x');
    expect(destinoSeguro('/%5Cevil.com')).toBe('/%5Cevil.com');
  });
});
