import { screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { equipoSinActivar, montar, sinSesion } from './pruebas/arbol';

describe('App', () => {
  it('monta y, sin credencial de equipo, muestra la pantalla de activación', async () => {
    equipoSinActivar();
    sinSesion();
    montar('/activar');
    expect(await screen.findByRole('heading', { level: 1, name: 'Activar este equipo' })).toBeInTheDocument();
  });
});
