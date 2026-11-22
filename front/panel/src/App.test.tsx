import { screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { montar, sinSesion } from './pruebas/arbol';

describe('App', () => {
  it('sin sesión muestra la pantalla de ingreso con GRIFO', async () => {
    sinSesion();
    montar('/');
    expect(await screen.findByRole('heading', { level: 1, name: 'GRIFO' })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Ingresar' })).toBeInTheDocument();
  });
});
