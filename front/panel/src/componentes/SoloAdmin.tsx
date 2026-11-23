import { useSesion } from '@grifo/compartido/sesion';
import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { CabeceraDePagina } from './CabeceraDePagina';

/** Página corta con un mensaje y el enlace de vuelta a Personal: sin permiso, no encontrado. */
export function PaginaConMensaje({ titulo, mensaje }: { titulo: string; mensaje: string }) {
  return (
    <div className="panel-vacio-pagina">
      <CabeceraDePagina titulo={titulo} />
      <section className="g-tarjeta panel-vacio">
        <p>{mensaje}</p>
        <Link className="g-boton g-boton--secundario panel-vacio__enlace" to="/personal">
          Volver a Personal
        </Link>
      </section>
    </div>
  );
}

/** Escribir y ver fichas, programación y anomalías es solo del administrador: otro rol ve un aviso y no se pide nada. */
export function SoloAdmin({ titulo, mensaje, children }: { titulo: string; mensaje: string; children: ReactNode }) {
  const { estado } = useSesion();
  if (estado.tipo !== 'activa' || estado.usuario.rol !== 'ADMIN') return <PaginaConMensaje titulo={titulo} mensaje={mensaje} />;
  return children;
}
