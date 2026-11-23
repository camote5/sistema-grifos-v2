import { ErrorDeApi } from '@grifo/compartido/api';

export type ErroresDeFormulario<C extends string> = { campos: Partial<Record<C, string>>; general?: string };

/**
 * Reparte el rechazo de la API entre los campos del formulario (`errores` de un 400) y un mensaje general.
 * `deConflicto` decide a qué campo pertenece un 409 (por ejemplo «Ya existe un usuario con el nombre …»).
 */
export function erroresDeApi<C extends string>(
  fallo: unknown,
  campos: ReadonlyArray<C>,
  porDefecto: string,
  deConflicto?: (error: ErrorDeApi) => C | undefined,
): ErroresDeFormulario<C> {
  if (!(fallo instanceof ErrorDeApi)) return { campos: {}, general: porDefecto };
  const encontrados: Partial<Record<C, string>> = {};
  for (const campo of campos) {
    const mensaje = fallo.errores[campo];
    if (mensaje !== undefined) encontrados[campo] = mensaje;
  }
  const delConflicto = fallo.estado === 409 ? deConflicto?.(fallo) : undefined;
  if (delConflicto !== undefined) encontrados[delConflicto] = fallo.detalle;
  // Los campos marcados ya dicen qué corregir; sin ninguno, el detalle va como mensaje general.
  return Object.keys(encontrados).length > 0 ? { campos: encontrados } : { campos: {}, general: fallo.detalle };
}
