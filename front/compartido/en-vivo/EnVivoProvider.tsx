import { createContext, useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { crearConexion } from './conexion';
import type { Conexion, EstadoDeConexion } from './conexion';

export interface ValorEnVivo {
  conexion: Conexion;
  estado: EstadoDeConexion;
}

export const ContextoEnVivo = createContext<ValorEnVivo | null>(null);

/** Dueño de la única conexión en vivo: se abre al montar y se cierra al desmontar. */
export function EnVivoProvider({
  pedirTicket,
  abrir,
  children,
}: {
  pedirTicket: () => Promise<string>;
  abrir?: ((url: string) => EventSource) | undefined;
  children: ReactNode;
}) {
  // Se crea una sola vez; las props posteriores no recrean la conexión.
  const [conexion] = useState(() => crearConexion({ pedirTicket, abrir }));
  const [estado, setEstado] = useState<EstadoDeConexion>(conexion.estado());

  useEffect(() => {
    const quitar = conexion.alCambiarEstado(setEstado);
    conexion.iniciar();
    return () => {
      quitar();
      conexion.cerrar();
    };
  }, [conexion]);

  return <ContextoEnVivo value={{ conexion, estado }}>{children}</ContextoEnVivo>;
}
