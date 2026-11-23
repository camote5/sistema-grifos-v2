import { Boton, Campo } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link } from 'react-router';
import type { TipoDeReporte } from '../../consultas/useReporte';

export const TIPOS: ReadonlyArray<{ tipo: TipoDeReporte; nombre: string; campo: string; ejemplo: string; patron: string; formato?: string }> = [
  { tipo: 'diario', nombre: 'Diario', campo: 'Fecha', ejemplo: '2026-11-22', patron: '\\d{4}-\\d{2}-\\d{2}' },
  { tipo: 'semanal', nombre: 'Semanal', campo: 'Semana', ejemplo: '2026-W47', patron: '\\d{4}-W\\d{2}', formato: 'AAAA-Www' },
  { tipo: 'mensual', nombre: 'Mensual', campo: 'Mes', ejemplo: '2026-11', patron: '\\d{4}-\\d{2}', formato: 'AAAA-MM' },
];

export type Alcance = 'estacion' | 'todas';

/**
 * Valida la clave del período antes de pedirla (vacía es válida: la API usa el período actual). Los
 * navegadores sin selector de semana o mes (Firefox y Safari de escritorio) muestran un campo de texto
 * en su lugar: el formato se pide en el mensaje y la API sigue mandando (422).
 */
export function validarClave(tipo: TipoDeReporte, texto: string): string | null {
  const definicion = TIPOS.find((t) => t.tipo === tipo)!;
  const limpio = texto.trim();
  if (limpio === '' || new RegExp(`^${definicion.patron}$`).test(limpio)) return null;
  return `Escribe ${tipo === 'diario' ? 'la fecha' : tipo === 'semanal' ? 'la semana' : 'el mes'} como ${definicion.ejemplo}`;
}

/** `week` y `month` no existen en todos los navegadores: donde faltan, el propio navegador los trata como `text`. */
const tipoDeCampo = (tipo: TipoDeReporte): 'date' | 'week' | 'month' =>
  tipo === 'diario' ? 'date' : tipo === 'semanal' ? 'week' : 'month';

type SelectorDePeriodoProps = {
  tipo: TipoDeReporte;
  /** La clave que se muestra: la de la URL o, sin ella, la del período actual que respondió la API. */
  clave: string;
  alcance: Alcance;
  /** Enlace de cada pestaña (cambia el tipo; la clave se reinicia). */
  hrefDeTipo: (tipo: TipoDeReporte) => string;
  alFiltrar: (cambio: { clave: string; alcance: Alcance }) => void;
};

/** Pestañas Diario / Semanal / Mensual como enlaces, y el formulario con la clave, el alcance y «Filtrar». */
export function SelectorDePeriodo({ tipo, clave, alcance, hrefDeTipo, alFiltrar }: SelectorDePeriodoProps) {
  const definicion = TIPOS.find((t) => t.tipo === tipo)!;
  const [borrador, setBorrador] = useState({ clave, alcance });
  const [deUrl, setDeUrl] = useState({ tipo, clave, alcance });
  const [error, setError] = useState<string | undefined>();
  // Si la URL cambia por fuera (pestañas, atrás/adelante) se recoge sin efecto.
  if (deUrl.tipo !== tipo || deUrl.clave !== clave || deUrl.alcance !== alcance) {
    setDeUrl({ tipo, clave, alcance });
    setBorrador({ clave, alcance });
    setError(undefined);
  }

  return (
    <div className="reportes-periodo">
      <nav aria-label="Tipo de reporte" className="panel-pestanas">
        {TIPOS.map((t) => (
          <Link key={t.tipo} to={hrefDeTipo(t.tipo)} aria-current={t.tipo === tipo ? 'page' : undefined}>
            {t.nombre}
          </Link>
        ))}
      </nav>
      <search>
        <form
          className="g-tarjeta reportes-filtros"
          aria-label="Período del reporte"
          noValidate
          onSubmit={(evento) => {
            evento.preventDefault();
            const mensaje = validarClave(tipo, borrador.clave);
            setError(mensaje ?? undefined);
            if (mensaje === null) alFiltrar({ clave: borrador.clave.trim(), alcance: borrador.alcance });
          }}
        >
          <Campo
            etiqueta={definicion.campo}
            {...(definicion.formato !== undefined && { ayuda: `Formato ${definicion.formato}, por ejemplo ${definicion.ejemplo}` })}
            {...(error !== undefined && { error })}>
            <input
              type={tipoDeCampo(tipo)}
              name="clave"
              value={borrador.clave}
              placeholder={definicion.ejemplo}
              pattern={definicion.patron}
              onChange={(e) => {
                setBorrador((previo) => ({ ...previo, clave: e.target.value }));
                setError(undefined);
              }}
            />
          </Campo>
          <Campo etiqueta="Alcance">
            <select value={borrador.alcance} onChange={(e) => setBorrador((previo) => ({ ...previo, alcance: e.target.value === 'todas' ? 'todas' : 'estacion' }))}>
              <option value="estacion">Esta estación</option>
              <option value="todas">Todas las estaciones</option>
            </select>
          </Campo>
          <Boton type="submit" variante="primario">
            Filtrar
          </Boton>
        </form>
      </search>
    </div>
  );
}
