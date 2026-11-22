import { render, screen } from '@testing-library/react';
import { App } from './App';

describe('App', () => {
  it('muestra GRIFO en el encabezado de la pantalla inicial', () => {
    render(<App />);
    expect(screen.getByRole('heading', { level: 1, name: 'GRIFO' })).toBeInTheDocument();
  });
});
