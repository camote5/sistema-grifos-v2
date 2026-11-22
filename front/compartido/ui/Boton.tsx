import type { ComponentProps } from 'react';

type BotonProps = ComponentProps<'button'> & {
  variante?: 'primario' | 'secundario' | 'peligro';
};

/** Envoltorio del `<button>` nativo: reenvía el resto de props (`{...props}` solo aquí, por ser un wrapper). */
export function Boton({ variante = 'secundario', type = 'button', className, ...props }: BotonProps) {
  const clases = className === undefined ? `g-boton g-boton--${variante}` : `g-boton g-boton--${variante} ${className}`;
  return <button type={type} className={clases} {...props} />;
}
