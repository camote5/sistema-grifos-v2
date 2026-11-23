import { readFileSync } from 'node:fs';
import { render, screen } from '@testing-library/react';
import { Pastilla } from './Pastilla';


describe('base visual', () => {
  it('Pastilla tiene el tono azul', () => {
    render(<Pastilla tono="azul">Informativo</Pastilla>);
    expect(screen.getByText('Informativo')).toHaveClass('g-pastilla', 'g-pastilla--azul');
  });

  it('estilos.css solo usa la fuente de Inter (variable) y la define con Inter', () => {
    // Vitest corre desde front/compartido.
    const css = readFileSync('ui/estilos.css', 'utf8');
    const usos = [...css.matchAll(/font-family\s*:\s*([^;]+);/g)].map((m) => m[1]?.trim());
    const definicion = /--g-fuente\s*:\s*([^;]+);/.exec(css)?.[1];
    expect(definicion).toMatch(/Inter/);
    expect(usos.length).toBeGreaterThan(0);
    // La propia definición de la variable no es un `font-family:`; todo uso es la variable.
    expect(usos.every((uso) => uso === 'var(--g-fuente)')).toBe(true);
  });
});
