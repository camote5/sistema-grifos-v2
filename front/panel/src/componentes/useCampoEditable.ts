import { useState } from 'react';

/**
 * Valor de un campo de formulario que sigue al dato del servidor mientras la persona no lo toque: si el dato
 * cambia (otro administrador, un refresco) el campo muestra el nuevo; desde que se edita, manda lo escrito.
 */
export function useCampoEditable<T>(delServidor: T): [T, (valor: T) => void] {
  const [editado, fijar] = useState<{ valor: T } | undefined>();
  return [editado === undefined ? delServidor : editado.valor, (valor) => fijar({ valor })];
}
