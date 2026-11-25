import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { servidor } from '../pruebas/preparar';
import { crearGestorDeSesion } from './gestor';
import { SesionProvider } from './SesionProvider';
import { useSesion } from './useSesion';

const BASE = 'http://api.prueba';

function Sonda() {
  const { estado } = useSesion();
  return <p>{estado.tipo === 'activa' ? `hola ${estado.usuario.nombre}` : estado.tipo}</p>;
}

function SondaConPin() {
  const { estado, iniciarConPin, confirmarAprobacion } = useSesion();
  return (
    <>
      <p>{estado.tipo}</p>
      <button type="button" onClick={() => void iniciarConPin(7, '2580')}>
        Entrar con PIN
      </button>
      <button type="button" onClick={() => void confirmarAprobacion()}>
        Confirmar
      </button>
    </>
  );
}

describe('SesionProvider', () => {
  it('useSesion ve cargando y luego activa tras restaurar', async () => {
    servidor.use(
      http.post(`${BASE}/api/v1/auth/renovar-sesion`, () =>
        HttpResponse.json({
          token: 't',
          tipo: 'Bearer',
          expiraEnSegundos: 900,
          usuario: { id: 1, username: 'ana', nombre: 'Ana', rol: 'ADMIN', activo: true },
        }),
      ),
    );
    const gestor = crearGestorDeSesion({ base: BASE });
    render(
      <SesionProvider gestor={gestor}>
        <Sonda />
      </SesionProvider>,
    );
    expect(screen.getByText('cargando')).toBeInTheDocument();
    await gestor.restaurar();
    expect(await screen.findByText('hola Ana')).toBeInTheDocument();
  });

  it('useSesion entrega el ingreso con PIN y la confirmación: pendiente y luego activa', async () => {
    const usuario = { id: 7, username: 'rosa', nombre: 'Rosa', rol: 'OPERADOR', activo: true };
    const respuesta = (estado: string) =>
      HttpResponse.json({ token: 't', tipo: 'Bearer', expiraEnSegundos: 900, usuario, terminal: { id: 1, estado } });
    servidor.use(
      http.post(`${BASE}/api/v1/auth/login-pin`, () => respuesta('PENDIENTE')),
      http.post(`${BASE}/api/v1/auth/renovar`, () => respuesta('ACTIVA')),
    );
    render(
      <SesionProvider gestor={crearGestorDeSesion({ base: BASE })}>
        <SondaConPin />
      </SesionProvider>,
    );
    const usuaria = userEvent.setup();
    await usuaria.click(screen.getByRole('button', { name: 'Entrar con PIN' }));
    expect(await screen.findByText('pendiente')).toBeInTheDocument();
    await usuaria.click(screen.getByRole('button', { name: 'Confirmar' }));
    expect(await screen.findByText('activa')).toBeInTheDocument();
  });
});
