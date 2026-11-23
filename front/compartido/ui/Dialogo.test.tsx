import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Dialogo } from './Dialogo';

describe('Dialogo', () => {
  it('cerrado no se muestra', () => {
    render(<Dialogo abierto={false} titulo="Anular venta" onCerrar={() => {}}>Contenido</Dialogo>);
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('abierto se abre como modal, con nombre y foco dentro', () => {
    render(
      <Dialogo abierto titulo="Anular venta" onCerrar={() => {}}>
        <button type="button">Confirmar</button>
      </Dialogo>,
    );
    const dialogo = screen.getByRole('dialog', { name: 'Anular venta' });
    expect(dialogo).toHaveAttribute('open');
    expect(dialogo.contains(document.activeElement)).toBe(true);
  });

  it('Escape llama onCerrar', async () => {
    const onCerrar = vi.fn();
    render(<Dialogo abierto titulo="Anular venta" onCerrar={onCerrar}>Contenido</Dialogo>);
    await userEvent.keyboard('{Escape}');
    expect(onCerrar).toHaveBeenCalledTimes(1);
  });

  it('el botón Cerrar llama onCerrar', async () => {
    const onCerrar = vi.fn();
    render(<Dialogo abierto titulo="Anular venta" onCerrar={onCerrar}>Contenido</Dialogo>);
    await userEvent.click(screen.getByRole('button', { name: 'Cerrar' }));
    expect(onCerrar).toHaveBeenCalledTimes(1);
  });

  it('se cierra cuando abierto pasa a false', () => {
    const { rerender } = render(<Dialogo abierto titulo="Anular venta" onCerrar={() => {}}>x</Dialogo>);
    rerender(<Dialogo abierto={false} titulo="Anular venta" onCerrar={() => {}}>x</Dialogo>);
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });
});
