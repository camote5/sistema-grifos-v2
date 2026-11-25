import type { Equipo } from '../consultas/useEquipo';

type DatosDelEquipoProps = {
  equipo: Equipo;
  /** Estado de la conexión en vivo, ya redactado («En vivo», «Se conecta al ingresar»…). */
  conexion: string;
};

const LISTA = new Intl.ListFormat('es', { style: 'long', type: 'conjunction' });

/** «22:00:00» → «22:00». */
const hhmm = (hora: string | undefined) => (hora ?? '').slice(0, 5);

/** La isla como la dice el piso: «I-03» → «3». */
const islaCorta = (codigo: string) => codigo.replace(/^I-0*/, '') || codigo;

/** Columna oscura del ingreso: de qué equipo se trata, dónde está y qué turno corre. */
export function DatosDelEquipo({ equipo, conexion }: DatosDelEquipoProps) {
  const ubicacion = [
    equipo.islaCodigo ? `Isla ${islaCorta(equipo.islaCodigo)}` : undefined,
    `Estación ${equipo.estacionCodigo ?? ''}`,
  ]
    .filter(Boolean)
    .join(' · ');
  const turno = equipo.turno ? `${equipo.turno.nombre} · ${hhmm(equipo.turno.horaInicio)}–${hhmm(equipo.turno.horaFin)}` : 'Sin turno';
  const mangueras = equipo.mangueras?.length ? LISTA.format((equipo.mangueras ?? []).map(String)) : 'Sin mangueras';

  return (
    <>
      <div className="t-equipo__cabeza">
        <span className="t-equipo__rotulo">Equipo activado</span>
        <h1 className="t-equipo__titulo">Terminal {equipo.codigo}</h1>
        <p className="t-equipo__ubicacion">{ubicacion}</p>
      </div>
      <dl className="t-equipo__datos">
        <div>
          <dt>Turno</dt>
          <dd>{turno}</dd>
        </div>
        <div>
          <dt>Mangueras</dt>
          <dd>{mangueras}</dd>
        </div>
        <div>
          <dt>Conexión</dt>
          <dd>{conexion}</dd>
        </div>
      </dl>
    </>
  );
}
