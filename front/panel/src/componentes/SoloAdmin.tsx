import { useSesion } from '@grifo/compartido/sesion';
import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { CabeceraDePagina } from './CabeceraDePagina';

type Regreso = { a: string; texto: string };
const A_PERSONAL: Regreso = { a: '/personal', texto: 'Volver a Personal' };

/** Página corta con un mensaje y un enlace de vuelta (por defecto a Personal): sin permiso, no encontrado. */
export function PaginaConMensaje({ titulo, mensaje, volver = A_PERSONAL }: { titulo: string; mensaje: string; volver?: Regreso }) {
  return (
    <div className="panel-vacio-pagina">
      <CabeceraDePagina titulo={titulo} />
      <section className="g-tarjeta panel-vacio">
        <p>{mensaje}</p>
        <Link className="g-boton g-boton--secundario panel-vacio__enlace" to={volver.a}>
          {volver.texto}
        </Link>
      </section>
    </div>
  );
}

/** Escribir y ver fichas, programación y anomalías es solo del administrador: otro rol ve un aviso y no se pide nada. */
export function SoloAdmin({
  titulo,
  mensaje,
  volver,
  children,
}: {
  titulo: string;
  mensaje: string;
  volver?: Regreso;
  children: ReactNode;
}) {
  const { estado } = useSesion();
  if (estado.tipo !== 'activa' || estado.usuario.rol !== 'ADMIN') {
    return <PaginaConMensaje titulo={titulo} mensaje={mensaje} {...(volver !== undefined && { volver })} />;
  }
  return children;
}
