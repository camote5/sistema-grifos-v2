import { render, screen } from '@testing-library/react';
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
});
