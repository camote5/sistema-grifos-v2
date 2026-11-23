import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Dialogo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useState } from 'react';
import { useParams, useSearchParams } from 'react-router';
import { ZonaDeAviso, mensajeDeError } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { PaginaConMensaje, SoloAdmin } from '../../componentes/SoloAdmin';
import { fechaCorta, periodoDeUrl, sumarDias, validarPeriodo } from '../../componentes/periodo';
import type { Periodo } from '../../componentes/periodo';
import { SelectorDePeriodo } from '../../componentes/SelectorDePeriodo';
import { hoyEnLima, horaDeLima } from '../../componentes/texto';
import { useProgramacion } from '../../consultas/useProgramacion';
import { useJornadas, useResumenDePersonal, useTrabajador } from '../../consultas/usePersonal';
import type { Jornada, ResumenDeTrabajador, Trabajador } from '../../consultas/usePersonal';
import { CorregirJornada } from './CorregirJornada';
import { calificacion, duracion } from './etiquetas';
import { VolverAPersonal, idDeRuta } from './vistas';
import './personal.css';

const CIERRES: Readonly<Record<string, string>> = { TRABAJADOR: 'Cerrar turno', ADMINISTRADOR: 'Corregida', SIN_CIERRE: 'Cerrada sola' };
const textoDeCierre = (codigo: string | null | undefined): string => (codigo == null || codigo === '' ? 'Abierta' : (CIERRES[codigo] ?? codigo));

/** `/personal/trabajadores/:id/ficha`: datos, horario de 7 días, resumen y jornadas del período. Solo el administrador. */
export function Ficha() {
  const id = idDeRuta(useParams().id);
  return (
    <SoloAdmin titulo="Trabajador" mensaje="Solo el administrador puede ver la ficha del trabajador.">
      {typeof id === 'number' ? <Pagina id={id} /> : <NoEncontrado />}
    </SoloAdmin>
  );
}

const NoEncontrado = () => <PaginaConMensaje titulo="Trabajador" mensaje="No encontramos a ese trabajador" />;

function Pagina({ id }: { id: number }) {
  const consulta = useTrabajador(id);
  if (consulta.data === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) return <NoEncontrado />;
    return (
      <div className="personal">
        <CabeceraDePagina titulo="Trabajador" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudo cargar al trabajador')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
            <VolverAPersonal />
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <Contenido trabajador={consulta.data} />;
}

function Contenido({ trabajador }: { trabajador: Trabajador }) {
  const id = trabajador.id ?? 0;
  const [parametros, fijarParametros] = useSearchParams();
  const hoy = hoyEnLima();
  const periodo = periodoDeUrl(parametros, hoy);
  const periodoValido = validarPeriodo(periodo) === null;
  const [aviso, fijarAviso] = useState<Aviso | undefined>();
  const [corrigiendo, setCorrigiendo] = useState<Jornada | undefined>();

  const resumen = useResumenDePersonal(periodo.desde, periodo.hasta, periodoValido);
  const jornadas = useJornadas(id, periodo.desde, periodo.hasta, periodoValido);
  const proximos = useProgramacion(hoy, sumarDias(hoy, 6));
  const delPeriodo = resumen.data?.find((f) => f.trabajadorId === id);
  const dias = proximos.data?.find((f) => f.trabajadorId === id)?.dias ?? [];

  const hrefDe = (nuevo: Periodo) => `?${new URLSearchParams({ desde: nuevo.desde, hasta: nuevo.hasta })}`;
  const cerrar = () => setCorrigiendo(undefined);

  return (
    <div className="personal">
      <CabeceraDePagina
        titulo={trabajador.nombreCompleto ?? 'Trabajador'}
        subtitulo={`DNI ${trabajador.dni} · Teléfono ${trabajador.telefono ?? '—'} · Cuenta ${delPeriodo?.usuario ?? trabajador.username ?? '—'} · Ingresó el ${trabajador.fechaIngreso == null ? '—' : fechaCorta(trabajador.fechaIngreso)}`}
      >
        <VolverAPersonal />
      </CabeceraDePagina>
      <ZonaDeAviso aviso={aviso} />

      <section aria-labelledby="ficha-horario" className="personal-seccion">
        <h2 id="ficha-horario">Horario de los próximos 7 días</h2>
        {proximos.isError ? (
          <p role="alert" className="panel-aviso panel-aviso--error">
            {mensajeDeError(proximos.error, 'No se pudo cargar el horario')}
          </p>
        ) : dias.length === 0 ? (
          <p className="personal-ayuda">{proximos.isPending ? 'Cargando…' : 'Sin programación.'}</p>
        ) : (
          <ul className="personal-dias">
            {dias.map((d) => (
              <li key={d.fecha}>
                <Pastilla tono={d.turno == null ? 'gris' : 'azul'}>{`${fechaCorta(d.fecha ?? '')} · ${d.turno ?? 'Descanso'}`}</Pastilla>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section aria-labelledby="ficha-periodo" className="personal-seccion">
        <h2 id="ficha-periodo">{`Período del ${fechaCorta(periodo.desde)} al ${fechaCorta(periodo.hasta)}`}</h2>
        <SelectorDePeriodo periodo={periodo} hoy={hoy} hrefDe={hrefDe} alFiltrar={(nuevo) => fijarParametros(new URLSearchParams(hrefDe(nuevo).slice(1)))} />
        {periodoValido && (resumen.isError || jornadas.isError) && (
          <p role="alert" className="panel-aviso panel-aviso--error">
            {mensajeDeError(resumen.error ?? jornadas.error, 'No se pudo cargar el período')}
          </p>
        )}
        {periodoValido && resumen.isSuccess &&
          (delPeriodo === undefined ? (
            <p className="personal-ayuda">Sin control de horas: no tiene una cuenta de operador activa.</p>
          ) : (
            <TarjetasDelResumen fila={delPeriodo} />
          ))}
      </section>

      <section aria-labelledby="ficha-jornadas" className="personal-seccion">
        <h2 id="ficha-jornadas">Jornadas</h2>
        <div className="g-tarjeta personal-lista">
          {jornadas.data === undefined ? (
            periodoValido && !jornadas.isError && <p aria-busy="true">Cargando…</p>
          ) : (
            <Tabla
              nombre="Jornadas"
              filas={jornadas.data}
              clave={(j) => j.id ?? 0}
              vacio="Sin jornadas en el período."
              columnas={[
                { clave: 'fecha', titulo: 'Fecha', encabezadoDeFila: true, celda: (j) => (j.fecha == null ? '—' : fechaCorta(j.fecha)) },
                {
                  clave: 'turno',
                  titulo: 'Turno',
                  celda: (j) => (
                    <>
                      {j.turno} {j.programada === false && <Pastilla tono="ambar">sin programación</Pastilla>}
                    </>
                  ),
                },
                { clave: 'entrada', titulo: 'Entrada', celda: (j) => (j.entrada == null ? '—' : horaDeLima(j.entrada)) },
                { clave: 'salida', titulo: 'Salida', celda: (j) => (j.salida == null ? '—' : horaDeLima(j.salida)) },
                { clave: 'trabajado', titulo: 'Trabajado', celda: (j) => duracion(j.minutosTrabajados) },
                { clave: 'extra', titulo: 'Extra', celda: (j) => duracion(j.minutosExtra) },
                { clave: 'falta', titulo: 'En falta', celda: (j) => duracion(j.minutosFalta) },
                { clave: 'tardanza', titulo: 'Tardanza', celda: (j) => duracion(j.minutosTardanza) },
                {
                  clave: 'cierre',
                  titulo: 'Cierre',
                  celda: (j) => (
                    <div className="personal-calificacion">
                      {j.cierre === 'SIN_CIERRE' ? <Pastilla tono="rojo">{textoDeCierre(j.cierre)}</Pastilla> : <span>{textoDeCierre(j.cierre)}</span>}
                      {j.motivoCorreccion != null && j.motivoCorreccion !== '' && <span className="personal-suave">{j.motivoCorreccion}</span>}
                    </div>
                  ),
                },
                {
                  clave: 'acciones',
                  titulo: 'Acciones',
                  celda: (j) => (
                    <Boton aria-label={`Corregir la jornada del ${fechaCorta(j.fecha ?? '')}`} onClick={() => setCorrigiendo(j)}>
                      Corregir
                    </Boton>
                  ),
                },
              ]}
            />
          )}
        </div>
      </section>

      <Dialogo abierto={corrigiendo !== undefined} titulo={`Corregir la jornada del ${fechaCorta(corrigiendo?.fecha ?? '')}`} onCerrar={cerrar}>
        {corrigiendo !== undefined && (
          <CorregirJornada
            key={corrigiendo.id}
            jornada={corrigiendo}
            onCancelar={cerrar}
            onCorregida={() => {
              cerrar();
              fijarAviso({ tipo: 'ok', texto: 'Jornada corregida; los minutos se recalcularon.' });
            }}
          />
        )}
      </Dialogo>
    </div>
  );
}

function TarjetasDelResumen({ fila }: { fila: ResumenDeTrabajador }) {
  const nota = calificacion(fila.calificacion);
  return (
    <div className="personal-resumen">
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Calificación</span>
        <Pastilla tono={nota.tono}>{nota.texto}</Pastilla>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Días</span>
        <strong>{`${fila.diasTrabajados} trabajados de ${fila.diasProgramados} programados · ${fila.diasFaltados} faltas`}</strong>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Trabajado</span>
        <strong>{duracion(fila.minutosTrabajados)}</strong>
        <span className="personal-suave">{`de ${duracion(fila.minutosProgramados)} programadas · promedio ${duracion(fila.promedioMinutosPorDia)} por día`}</span>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Extra / en falta</span>
        <strong>{`${duracion(fila.minutosExtra)} / ${duracion(fila.minutosFalta)}`}</strong>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Tardanza</span>
        <strong>{duracion(fila.minutosTardanza)}</strong>
        <span className="personal-suave">{`${fila.tardanzas} tardanzas`}</span>
      </div>
    </div>
  );
}

