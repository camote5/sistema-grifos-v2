import { Link, useSearchParams } from 'react-router';
import { volverSeguro } from '../../componentes/destinoSeguro';

/** `?volver=` si es una ruta interna segura (por ejemplo, desde Programación); `null` si no hay o no es segura. */
export function useVolver(): string | null {
  return volverSeguro(useSearchParams()[0].get('volver'));
}

export function VolverAPersonal({ texto = 'Volver a Personal' }: { texto?: string }) {
  return (
    <Link className="g-boton g-boton--secundario personal-enlace" to={useVolver() ?? '/personal'}>
      {texto}
    </Link>
  );
}

/** El id de la ruta como entero positivo; `undefined` si falta y `null` si no es un id. */
export function idDeRuta(texto: string | undefined): number | null | undefined {
  if (texto === undefined) return undefined;
  const numero = Number(texto);
  return Number.isInteger(numero) && numero > 0 ? numero : null;
}
