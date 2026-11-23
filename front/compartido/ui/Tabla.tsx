import { useId } from 'react';
import type { ReactNode } from 'react';

type Columna<T> = {
  clave: string;
  titulo: string;
  celda: (fila: T) => ReactNode;
  alinear?: 'inicio' | 'fin';
  /** La celda identifica la fila (por ejemplo la hora): se pinta como `<th scope="row">`. */
  encabezadoDeFila?: boolean;
};

type TablaProps<T> = {
  /** Nombre de la tabla: lo anuncia el lector de pantalla y localiza la región. */
  nombre: string;
  columnas: ReadonlyArray<Columna<T>>;
  filas: ReadonlyArray<T>;
  /** Identificador estable de la fila en el dominio (id), usado como `key`. */
  clave: (fila: T) => string | number;
  vacio?: ReactNode;
};

/**
 * Tabla semántica dentro de una región con foco (se desplaza con teclado). Bajo 600 px de ancho del
 * contenedor las filas pasan a tarjetas; cada celda lleva `data-etiqueta` con su título de columna.
 */
export function Tabla<T>({ nombre, columnas, filas, clave, vacio = 'Sin datos' }: TablaProps<T>) {
  const idTitulo = useId();
  const clasesAlinear = (alinear: 'inicio' | 'fin' | undefined) =>
    alinear === 'fin' ? 'g-tabla__celda g-tabla__celda--fin' : 'g-tabla__celda';

  return (
    <div className="g-tabla" role="region" aria-labelledby={idTitulo} tabIndex={0}>
      <table>
        <caption id={idTitulo} className="g-solo-lector">
          {nombre}
        </caption>
        <thead>
          <tr>
            {columnas.map((columna) => (
              <th key={columna.clave} scope="col" className={clasesAlinear(columna.alinear)}>
                {columna.titulo}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {filas.length === 0 ? (
            <tr>
              <td className="g-tabla__vacio" colSpan={columnas.length}>
                {vacio}
              </td>
            </tr>
          ) : (
            filas.map((fila) => (
              <tr key={clave(fila)}>
                {columnas.map((columna) =>
                  columna.encabezadoDeFila ? (
                    <th key={columna.clave} scope="row" className={clasesAlinear(columna.alinear)}>
                      {columna.celda(fila)}
                    </th>
                  ) : (
                    <td key={columna.clave} data-etiqueta={columna.titulo} className={clasesAlinear(columna.alinear)}>
                      {columna.celda(fila)}
                    </td>
                  ),
                )}
              </tr>
            ))
          )}
        </tbody>
      </table>
    </div>
  );
}
