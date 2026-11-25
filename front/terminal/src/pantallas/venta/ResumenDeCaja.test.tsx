import { render, screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { CAJA } from '../../pruebas/arbol';
import { ResumenDeCaja } from './ResumenDeCaja';

describe('ResumenDeCaja', () => {
  it('muestra las ventas, el total y una fila por medio con los montos de la API, sin sumar nada', () => {
    render(<ResumenDeCaja caja={CAJA} />);
    const region = screen.getByRole('region', { name: 'Resumen de caja' });
    expect(within(region).getByText('37 ventas')).toBeInTheDocument();
    expect(within(region).getByText('S/ 2,845.60')).toBeInTheDocument();
    expect(within(region).getByText('Efectivo').nextElementSibling).toHaveTextContent('S/ 1,520.00');
    expect(within(region).getByText('Tarjeta').nextElementSibling).toHaveTextContent('S/ 905.60');
    expect(within(region).getByText('Billetera').nextElementSibling).toHaveTextContent('S/ 420.00');
    expect(within(region).queryByText('Crédito')).not.toBeInTheDocument();
  });

  it('una sola venta dice «1 venta» y el crédito se rotula «Crédito»', () => {
    render(<ResumenDeCaja caja={{ ...CAJA, resumen: { ...CAJA.resumen, ventas: 1, porMedioDePago: { CREDITO: 80 } } }} />);
    expect(screen.getByText('1 venta')).toBeInTheDocument();
    expect(screen.getByText('Crédito').nextElementSibling).toHaveTextContent('S/ 80.00');
  });

  it('sin resumen no inventa cifras', () => {
    render(<ResumenDeCaja caja={{ id: 1 }} />);
    expect(screen.getByText('0 ventas')).toBeInTheDocument();
    expect(screen.getByText('S/ 0.00')).toBeInTheDocument();
  });
});
