import { useSesion } from '@grifo/compartido/sesion';
import { Link } from 'react-router';
import type { ReactNode } from 'react';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';

export function VolverAPersonal({ a = '/personal', texto = 'Volver a Personal' }: { a?: string; texto?: string }) {
  return (
    <Link className="g-boton g-boton--secundario personal-enlace" to={a}>
      {texto}
    </Link>
  );
}

/** Página corta con un mensaje y el enlace de vuelta: sin permiso, no encontrado. */
export function PaginaConMensaje({ titulo, mensaje }: { titulo: string; mensaje: string }) {
  return (
    <div className="personal">
      <CabeceraDePagina titulo={titulo} />
      <section className="g-tarjeta personal-vacio">
        <p>{mensaje}</p>
        <VolverAPersonal />
      </section>
    </div>
  );
}

/** Escribir y ver fichas es solo del administrador: otro rol ve un aviso y no se pide nada a la API. */
export function SoloAdmin({ titulo, mensaje, children }: { titulo: string; mensaje: string; children: ReactNode }) {
  const { estado } = useSesion();
  if (estado.tipo !== 'activa' || estado.usuario.rol !== 'ADMIN') return <PaginaConMensaje titulo={titulo} mensaje={mensaje} />;
  return children;
}

/** El id de la ruta como entero positivo; `undefined` si falta y `null` si no es un id. */
export function idDeRuta(texto: string | undefined): number | null | undefined {
  if (texto === undefined) return undefined;
  const numero = Number(texto);
  return Number.isInteger(numero) && numero > 0 ? numero : null;
}
