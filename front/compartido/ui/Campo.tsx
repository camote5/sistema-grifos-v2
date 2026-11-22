import type { ReactNode } from 'react';

type CampoProps = {
  etiqueta: string;
  ayuda?: string;
  error?: string;
  /** El control (input, select, textarea); queda dentro del `<label>`, que le da su nombre accesible. */
  children: ReactNode;
};

/**
 * Etiqueta + control + ayuda/error. La ayuda y el error van fuera del `<label>` para no ensuciar el
 * nombre del control; el error es `role="alert"`, así se anuncia al aparecer.
 */
export function Campo({ etiqueta, ayuda, error, children }: CampoProps) {
  return (
    <div className="g-campo">
      <label className="g-campo__etiqueta">
        <span>{etiqueta}</span>
        {children}
      </label>
      {ayuda !== undefined && <p className="g-campo__ayuda">{ayuda}</p>}
      {error !== undefined && (
        <p className="g-campo__error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
