import { Boton, Pastilla, Tabla } from '@grifo/compartido/ui';
import { Link, useSearchParams } from 'react-router';
import { mensajeDeError } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { fechaCorta, periodoDeUrl, validarPeriodo } from '../../componentes/periodo';
import type { Periodo } from '../../componentes/periodo';
import { SelectorDePeriodo } from '../../componentes/SelectorDePeriodo';
import { SoloAdmin } from '../../componentes/SoloAdmin';
import { hoyEnLima } from '../../componentes/texto';
import { useAnomalias } from '../../consultas/usePersonal';
import './anomalias.css';

const TIPOS: Readonly<Record<string, string>> = {
  SIN_CIERRE: 'Cerrada sola',
  JORNADA_LARGA: 'Más de 16 h',
  DESCANSO_CORTO: 'Descanso corto',
  NO_PROGRAMADA: 'Sin programación',
  SESION_DOBLE: 'Sesión doble',
};
const GRAVES = new Set(['SIN_CIERRE', 'SESION_DOBLE']);

/** `/anomalias?desde=&hasta=`: lo raro del período para revisarlo antes del pago. Solo el administrador. */
export function Anomalias() {
  return (
    <SoloAdmin titulo="Anomalías del personal" mensaje="Solo el administrador puede ver las anomalías del personal.">
      <Pagina />
    </SoloAdmin>
  );
}

function Pagina() {
  const [parametros, fijarParametros] = useSearchParams();
  const hoy = hoyEnLima();
  const periodo = periodoDeUrl(parametros, hoy);
  const periodoValido = validarPeriodo(periodo) === null;
  const consulta = useAnomalias(periodo.desde, periodo.hasta, periodoValido);
  const conPeriodo = `?${new URLSearchParams({ desde: periodo.desde, hasta: periodo.hasta })}`;
  const hrefDe = (nuevo: Periodo) => `?${new URLSearchParams({ desde: nuevo.desde, hasta: nuevo.hasta })}`;

  return (
    <div className="anomalias">
      <CabeceraDePagina
        titulo="Anomalías del personal"
        subtitulo={`Revísalas antes del pago: del ${fechaCorta(periodo.desde)} al ${fechaCorta(periodo.hasta)}.`}
      >
        <Link className="g-boton g-boton--secundario anomalias-enlace" to="/personal">
          Volver a Personal
        </Link>
      </CabeceraDePagina>
      <SelectorDePeriodo periodo={periodo} hoy={hoy} hrefDe={hrefDe} alFiltrar={(nuevo) => fijarParametros(new URLSearchParams(hrefDe(nuevo).slice(1)))} />
      {periodoValido && consulta.isError && (
        <div role="alert" className="panel-error">
          <p>{mensajeDeError(consulta.error, 'No se pudieron cargar las anomalías')}</p>
          <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
        </div>
      )}
      <section aria-label="Lista de anomalías" className="g-tarjeta anomalias-lista">
        {consulta.data === undefined ? (
          periodoValido && !consulta.isError && <p aria-busy="true">Cargando…</p>
        ) : (
          <Tabla
            nombre="Anomalías del personal"
            // Varios intentos rechazados del mismo trabajador el mismo día son filas distintas: el índice las separa
            // (la lista llega entera de la API y no se reordena aquí).
            filas={consulta.data.map((a, i) => ({ ...a, i }))}
            clave={(a) => `${a.i}|${a.tipo}|${a.trabajadorId ?? a.trabajador}|${a.fecha}`}
            vacio="Sin anomalías en el período."
            columnas={[
              { clave: 'fecha', titulo: 'Fecha', encabezadoDeFila: true, celda: (a) => (a.fecha == null ? '—' : fechaCorta(a.fecha)) },
              {
                clave: 'trabajador',
                titulo: 'Trabajador',
                celda: (a) =>
                  a.trabajadorId == null ? (
                    a.trabajador
                  ) : (
                    <Link to={{ pathname: `/personal/trabajadores/${a.trabajadorId}/ficha`, search: conPeriodo }}>{a.trabajador}</Link>
                  ),
              },
              {
                clave: 'anomalia',
                titulo: 'Anomalía',
                celda: (a) => <Pastilla tono={GRAVES.has(a.tipo ?? '') ? 'rojo' : 'ambar'}>{TIPOS[a.tipo ?? ''] ?? a.tipo ?? ''}</Pastilla>,
              },
              { clave: 'detalle', titulo: 'Detalle', celda: (a) => a.detalle },
            ]}
          />
        )}
      </section>
    </div>
  );
}
