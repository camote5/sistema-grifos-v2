import { render, screen, within } from '@testing-library/react';
import { Tabla } from './Tabla';

type Surtidor = { id: number; nombre: string; producto: string };

const filas: Surtidor[] = [
  { id: 7, nombre: 'Surtidor 1', producto: 'Diésel' },
  { id: 9, nombre: 'Surtidor 2', producto: 'Gasohol 90' },
];

const columnas = [
  { clave: 'nombre', titulo: 'Surtidor', celda: (f: Surtidor) => f.nombre },
  { clave: 'producto', titulo: 'Producto', celda: (f: Surtidor) => f.producto, alinear: 'fin' as const },
];

describe('Tabla', () => {
  it('se encuentra como región con nombre y es alcanzable con teclado', () => {
    render(<Tabla nombre="Surtidores" columnas={columnas} filas={filas} clave={(f) => f.id} />);
    const region = screen.getByRole('region', { name: 'Surtidores' });
    expect(region).toHaveAttribute('tabindex', '0');
    expect(within(region).getByRole('table')).toBeInTheDocument();
  });

  it('pinta encabezados y celdas', () => {
    render(<Tabla nombre="Surtidores" columnas={columnas} filas={filas} clave={(f) => f.id} />);
    expect(screen.getByRole('columnheader', { name: 'Producto' })).toBeInTheDocument();
    expect(screen.getAllByRole('row')).toHaveLength(3);
    expect(screen.getByRole('cell', { name: 'Gasohol 90' })).toBeInTheDocument();
  });

  it('etiqueta cada celda con el título de su columna para el modo tarjeta', () => {
    render(<Tabla nombre="Surtidores" columnas={columnas} filas={filas} clave={(f) => f.id} />);
    expect(screen.getByRole('cell', { name: 'Diésel' })).toHaveAttribute('data-etiqueta', 'Producto');
  });

  it('una columna marcada como encabezado de fila pinta th scope=row', () => {
    const conEncabezado = [{ ...columnas[0]!, encabezadoDeFila: true }, columnas[1]!];
    render(<Tabla nombre="Surtidores" columnas={conEncabezado} filas={filas} clave={(f) => f.id} />);
    expect(screen.getByRole('rowheader', { name: 'Surtidor 1' })).toHaveAttribute('scope', 'row');
  });

  it('muestra el texto de vacío cuando no hay filas', () => {
    render(<Tabla nombre="Surtidores" columnas={columnas} filas={[]} clave={(f) => f.id} vacio="Sin surtidores" />);
    expect(screen.getByText('Sin surtidores')).toBeInTheDocument();
  });

  it('usa la clave del dominio, no la posición: reordenar conserva los nodos', () => {
    const { rerender } = render(<Tabla nombre="Surtidores" columnas={columnas} filas={filas} clave={(f) => f.id} />);
    const antes = screen.getByRole('cell', { name: 'Surtidor 2' }).closest('tr');
    rerender(<Tabla nombre="Surtidores" columnas={columnas} filas={[...filas].reverse()} clave={(f) => f.id} />);
    expect(screen.getByRole('cell', { name: 'Surtidor 2' }).closest('tr')).toBe(antes);
  });
});
