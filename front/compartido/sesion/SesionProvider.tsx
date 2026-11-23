import { createContext, type ReactNode } from 'react';
import type { GestorDeSesion } from './gestor';

export const ContextoDeSesion = createContext<GestorDeSesion | null>(null);

/** Entrega el gestor de sesión (ya creado) a los componentes del árbol. */
export function SesionProvider({ gestor, children }: { gestor: GestorDeSesion; children: ReactNode }) {
  return <ContextoDeSesion value={gestor}>{children}</ContextoDeSesion>;
}
