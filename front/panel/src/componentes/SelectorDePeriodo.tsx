import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link } from 'react-router';
import { periodosRapidos, validarPeriodo } from './periodo';
import type { Periodo } from './periodo';

type SelectorDePeriodoProps = {
  /** El período aplicado (el de la URL). */
  periodo: Periodo;
  /** Hoy en Lima (AAAA-MM-DD): de él salen los atajos. */
  hoy: string;
  /** Enlace de cada atajo; conserva lo demás de la URL. */
  hrefDe: (periodo: Periodo) => string;
  alFiltrar: (periodo: Periodo) => void;
};

/**
 * Atajos (1.ª y 2.ª quincena, mes) como enlaces y «Desde/Hasta» en un formulario con «Ver». Un período al
 * revés se avisa con un mensaje y no se aplica; si la URL ya lo trae al revés, el mensaje también aparece.
 */
export function SelectorDePeriodo({ periodo, hoy, hrefDe, alFiltrar }: SelectorDePeriodoProps) {
  const [borrador, setBorrador] = useState(periodo);
  const [deUrl, setDeUrl] = useState(periodo);
  const [error, setError] = useState<string | undefined>();
  // Si la URL cambia por fuera (atajos, atrás/adelante) se recoge sin efecto.
  if (deUrl.desde !== periodo.desde || deUrl.hasta !== periodo.hasta) {
    setDeUrl(periodo);
    setBorrador(periodo);
    setError(undefined);
  }
  const aviso = error ?? validarPeriodo(periodo) ?? undefined;

  return (
    <div className="panel-periodo">
      <nav aria-label="Períodos rápidos" className="panel-pestanas">
        {periodosRapidos(hoy).map((p) => (
          <Link
            key={p.nombre}
            to={hrefDe(p)}
            aria-current={p.desde === periodo.desde && p.hasta === periodo.hasta ? 'page' : undefined}
          >
            {p.nombre}
          </Link>
        ))}
      </nav>
      <search>
        <form
          className="g-tarjeta panel-periodo__filtros"
          aria-label="Período"
          noValidate
          onSubmit={(evento) => {
            evento.preventDefault();
            // Sin fecha escrita queda la ya aplicada.
            const siguiente = { desde: borrador.desde || periodo.desde, hasta: borrador.hasta || periodo.hasta };
            const mensaje = validarPeriodo(siguiente);
            setError(mensaje ?? undefined);
            if (mensaje === null) alFiltrar(siguiente);
          }}
        >
          <Campo etiqueta="Desde" {...(aviso !== undefined && { error: aviso })}>
            <input
              type="date"
              name="desde"
              value={borrador.desde}
              onChange={(e) => {
                setBorrador((previo) => ({ ...previo, desde: e.target.value }));
                setError(undefined);
              }}
            />
          </Campo>
          <Campo etiqueta="Hasta">
            <input
              type="date"
              name="hasta"
              value={borrador.hasta}
              onChange={(e) => {
                setBorrador((previo) => ({ ...previo, hasta: e.target.value }));
                setError(undefined);
              }}
            />
          </Campo>
          <Boton type="submit" variante="primario">
            Ver
          </Boton>
        </form>
      </search>
    </div>
  );
}
