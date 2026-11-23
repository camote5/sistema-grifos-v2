import { Link } from 'react-router';

export function VolverAPersonal({ texto = 'Volver a Personal' }: { texto?: string }) {
  return (
    <Link className="g-boton g-boton--secundario personal-enlace" to="/personal">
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
