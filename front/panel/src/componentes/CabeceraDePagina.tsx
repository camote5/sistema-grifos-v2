import type { ReactNode } from 'react';
import { EstadoDeConexion } from './EstadoDeConexion';

type CabeceraDePaginaProps = {
  titulo: string;
  subtitulo?: ReactNode;
  /** Controles propios de la página (por ejemplo el selector de estación), junto a la pastilla de conexión. */
  children?: ReactNode;
};

/** Cabecera de cada página con sesión: título y subtítulo a la izquierda, conexión y controles a la derecha. */
export function CabeceraDePagina({ titulo, subtitulo, children }: CabeceraDePaginaProps) {
  return (
    <header className="cabecera-pagina">
      <div>
        <h1 className="cabecera-pagina__titulo">{titulo}</h1>
        {subtitulo !== undefined && <p className="cabecera-pagina__subtitulo">{subtitulo}</p>}
      </div>
      <div className="cabecera-pagina__acciones">
        <EstadoDeConexion />
        {children}
      </div>
    </header>
  );
}
