import type { ReactNode } from 'react';

type PastillaProps = {
  tono?: 'gris' | 'verde' | 'ambar' | 'rojo' | 'azul';
  /** Siempre lleva texto: el color solo refuerza el significado, nunca lo da. */
  children: ReactNode;
};

export function Pastilla({ tono = 'gris', children }: PastillaProps) {
  return <span className={`g-pastilla g-pastilla--${tono}`}>{children}</span>;
}
