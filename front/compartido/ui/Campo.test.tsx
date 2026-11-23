import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Campo } from './Campo';

describe('Campo', () => {
  it('asocia la etiqueta con el control', () => {
    render(
      <Campo etiqueta="Usuario">
        <input />
      </Campo>,
    );
    expect(screen.getByLabelText('Usuario')).toBeInTheDocument();
  });

  it('vincula la ayuda con el control por aria-describedby', () => {
    render(
      <Campo etiqueta="Usuario" ayuda="El que te dio el administrador">
        <input />
      </Campo>,
    );
    expect(screen.getByLabelText('Usuario')).toHaveAccessibleDescription('El que te dio el administrador');
    expect(screen.getByLabelText('Usuario')).not.toHaveAttribute('aria-invalid');
  });

  it('con error marca el control como inválido y lo describe; la ayuda también queda vinculada', () => {
    render(
      <Campo etiqueta="Monto" ayuda="En soles" error="Es obligatorio">
        <input />
      </Campo>,
    );
    const control = screen.getByLabelText('Monto');
    expect(control).toHaveAttribute('aria-invalid', 'true');
    expect(control).toHaveAccessibleDescription('En soles Es obligatorio');
    expect(screen.getByRole('alert')).toHaveTextContent('Es obligatorio');
  });

  it('conserva el id y el aria-describedby que ya traía el control', () => {
    render(
      <Campo etiqueta="Monto" error="Mal">
        <input id="mi-id" aria-describedby="otro" />
        </Campo>,
    );
    const control = screen.getByLabelText('Monto');
    expect(control).toHaveAttribute('id', 'mi-id');
    expect(control.getAttribute('aria-describedby')).toMatch(/^otro /);
  });
});
