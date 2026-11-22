import { cloneElement, useId } from 'react';
import type { ReactElement } from 'react';

type CampoProps = {
  etiqueta: string;
  ayuda?: string;
  error?: string;
  /** El control (input, select, textarea); queda dentro del `<label>`, que le da su nombre accesible. */
  children: ReactElement<{ id?: string; 'aria-describedby'?: string; 'aria-invalid'?: boolean }>;
};

/**
 * Etiqueta + control + ayuda/error. La ayuda y el error van fuera del `<label>` para no ensuciar el
 * nombre del control, pero se vinculan a él con `aria-describedby`; con error el control lleva
 * `aria-invalid`. El error es `role="alert"`, así se anuncia al aparecer.
 */
export function Campo({ etiqueta, ayuda, error, children }: CampoProps) {
  const base = useId();
  const idAyuda = `${base}-ayuda`;
  const idError = `${base}-error`;
  const describe = [children.props['aria-describedby'], ayuda !== undefined && idAyuda, error !== undefined && idError]
    .filter(Boolean)
    .join(' ');

  const control = cloneElement(children, {
    id: children.props.id ?? `${base}-control`,
    ...(describe !== '' && { 'aria-describedby': describe }),
    ...(error !== undefined && { 'aria-invalid': true }),
  });

  return (
    <div className="g-campo">
      <label className="g-campo__etiqueta">
        <span>{etiqueta}</span>
        {control}
      </label>
      {ayuda !== undefined && (
        <p id={idAyuda} className="g-campo__ayuda">
          {ayuda}
        </p>
      )}
      {error !== undefined && (
        <p id={idError} className="g-campo__error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
