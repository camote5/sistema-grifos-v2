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
import { useContratos, useHistorialLaboral, useJornadas, useResumenDePersonal, useTrabajador } from '../../consultas/usePersonal';
import type { Contrato, HistorialLaboral, Jornada, ResumenDeTrabajador, Trabajador } from '../../consultas/usePersonal';
import { CorregirJornada } from './CorregirJornada';
import { AnularContrato } from './AnularContrato';
import { calificacion, duracion, estadoDeContrato, planilla, textoDeVencimiento, tipoDeContrato } from './etiquetas';
import { FormularioContrato } from './FormularioContrato';
import { TerminarContrato } from './TerminarContrato';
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
  const [registrando, setRegistrando] = useState(false);
  const [terminando, setTerminando] = useState<Contrato | undefined>();
  const [anulando, setAnulando] = useState<Contrato | undefined>();
  const historial = useHistorialLaboral(id);
  const contratos = useContratos(id);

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

      <section aria-labelledby="ficha-contrato" className="personal-seccion">
        <h2 id="ficha-contrato">Contrato y antigüedad</h2>
        {historial.isError ? (
          <p role="alert" className="panel-aviso panel-aviso--error">
            {mensajeDeError(historial.error, 'No se pudo cargar el contrato')}
          </p>
        ) : historial.data === undefined ? (
          <p aria-busy="true">Cargando…</p>
        ) : (
          <TarjetasDelContrato historial={historial.data} />
        )}
        <Boton onClick={() => setRegistrando(true)}>Registrar contrato</Boton>
      </section>

      {historial.data !== undefined && (
        <section aria-labelledby="ficha-desde-ingreso" className="personal-seccion">
          <h2 id="ficha-desde-ingreso">
            {`Desde su ingreso (del ${fechaCorta(historial.data.desde ?? '')} al ${fechaCorta(historial.data.hasta ?? '')})`}
          </h2>
          {historial.data.total !== undefined && <DesdeSuIngreso fila={historial.data.total} />}
          {historial.data.antesDelPrimerContrato != null && (
            <p className="personal-ayuda">
              {`Incluye ${historial.data.antesDelPrimerContrato.dias} días desde su ingreso hasta su primer contrato registrado.`}
            </p>
          )}
          {(historial.data.huecos ?? []).map((h) => (
            <p key={h.desde} className="personal-ayuda">
              {`Sin contrato del ${fechaCorta(h.desde ?? '')} al ${fechaCorta(h.hasta ?? '')} (${h.dias} días): no se cuentan.`}
            </p>
          ))}
        </section>
      )}

      <section aria-labelledby="ficha-contratos" className="personal-seccion">
        <h2 id="ficha-contratos">Contratos</h2>
        <div className="g-tarjeta personal-lista">
          {contratos.isError ? (
            <p role="alert" className="panel-aviso panel-aviso--error">
              {mensajeDeError(contratos.error, 'No se pudieron cargar los contratos')}
            </p>
          ) : contratos.data === undefined ? (
            <p aria-busy="true">Cargando…</p>
          ) : (
            <Tabla
              nombre="Contratos"
              filas={contratos.data}
              clave={(c) => c.id ?? 0}
              vacio="Sin contratos registrados."
              columnas={[
                { clave: 'tipo', titulo: 'Tipo', encabezadoDeFila: true, celda: (c) => tipoDeContrato(c.tipo) },
                { clave: 'planilla', titulo: 'Planilla', celda: (c) => planilla(c.planilla).corto },
                { clave: 'cargo', titulo: 'Cargo', celda: (c) => c.cargo },
                { clave: 'vigencia', titulo: 'Vigencia', celda: (c) => vigencia(c) },
                {
                  clave: 'estado',
                  titulo: 'Estado',
                  celda: (c) => {
                    const estado = estadoDeContrato(c.estado);
                    return <Pastilla tono={estado.tono}>{estado.texto}</Pastilla>;
                  },
                },
                { clave: 'trabajados', titulo: 'Días trabajados', celda: (c) => trabajadosDe(historial.data, c) },
                { clave: 'faltas', titulo: 'Faltas', celda: (c) => faltasDe(historial.data, c) },
                {
                  clave: 'acciones',
                  titulo: 'Acciones',
                  celda: (c) => (
                    <div className="personal-botones">
                      {(c.estado === 'VIGENTE' || c.estado === 'FUTURO') && c.termino == null && (
                        <Boton aria-label={`Terminar el contrato del ${fechaCorta(c.fechaInicio ?? '')}`} onClick={() => setTerminando(c)}>
                          Terminar
                        </Boton>
                      )}
                      {c.estado !== 'ANULADO' && (
                        <Boton aria-label={`Anular el contrato del ${fechaCorta(c.fechaInicio ?? '')}`} onClick={() => setAnulando(c)}>
                          Anular
                        </Boton>
                      )}
                      {c.estado === 'ANULADO' && <span className="personal-suave">{c.motivoAnulacion}</span>}
                    </div>
                  ),
                },
              ]}
            />
          )}
        </div>
      </section>

      <Dialogo abierto={registrando} titulo="Registrar contrato" onCerrar={() => setRegistrando(false)}>
        {registrando && (
          <FormularioContrato
            trabajadorId={id}
            onCancelar={() => setRegistrando(false)}
            onRegistrado={() => {
              setRegistrando(false);
              fijarAviso({ tipo: 'ok', texto: 'Contrato registrado.' });
            }}
          />
        )}
      </Dialogo>
      <Dialogo abierto={terminando !== undefined} titulo="Terminar contrato" onCerrar={() => setTerminando(undefined)}>
        {terminando !== undefined && (
          <TerminarContrato
            trabajadorId={id}
            contrato={terminando}
            onCancelar={() => setTerminando(undefined)}
            onTerminado={() => {
              setTerminando(undefined);
              fijarAviso({ tipo: 'ok', texto: 'Contrato terminado.' });
            }}
          />
        )}
      </Dialogo>

      <Dialogo abierto={anulando !== undefined} titulo="Anular contrato" onCerrar={() => setAnulando(undefined)}>
        {anulando !== undefined && (
          <AnularContrato
            trabajadorId={id}
            contrato={anulando}
            onCancelar={() => setAnulando(undefined)}
            onAnulado={() => {
              setAnulando(undefined);
              fijarAviso({ tipo: 'ok', texto: 'Contrato anulado.' });
            }}
          />
        )}
      </Dialogo>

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

/**
 * «Del 01/06/2026 al 10/12/2026 · 6 meses» (o en días si dura menos de un mes), «Desde el 01/06/2026, sin fecha de
 * fin», o, si se terminó antes, «Del 01/06/2026 al 15/07/2026 · terminado (pactado hasta el 30/11/2026)».
 */
function vigencia(c: Contrato): string {
  const inicio = fechaCorta(c.fechaInicio ?? '');
  if (c.finEfectivo == null) return `Desde el ${inicio}, sin fecha de fin`;
  if (c.termino != null) {
    const pactado = c.fechaFin == null ? 'sin fecha de fin' : `pactado hasta el ${fechaCorta(c.fechaFin)}`;
    return `Del ${inicio} al ${fechaCorta(c.finEfectivo)} · terminado (${pactado})`;
  }
  const duracionTexto =
    c.duracionMeses == null ? '' : c.duracionMeses >= 1
      ? ` · ${c.duracionMeses} ${c.duracionMeses === 1 ? 'mes' : 'meses'}`
      : ` · ${c.duracionDias} ${c.duracionDias === 1 ? 'día' : 'días'}`;
  return `Del ${inicio} al ${fechaCorta(c.finEfectivo)}${duracionTexto}`;
}

const resumenDe = (historial: HistorialLaboral | undefined, c: Contrato) =>
  historial?.porContrato?.find((p) => p.contrato?.id === c.id)?.resumen;

function trabajadosDe(historial: HistorialLaboral | undefined, c: Contrato): string {
  const r = resumenDe(historial, c);
  return r == null ? '—' : `${r.diasTrabajados} de ${r.diasProgramados}`;
}

function faltasDe(historial: HistorialLaboral | undefined, c: Contrato): string {
  const r = resumenDe(historial, c);
  return r == null ? '—' : String(r.diasFaltados);
}

function TarjetasDelContrato({ historial }: { historial: HistorialLaboral }) {
  const vigente = historial.contratoVigente;
  return (
    <div className="personal-resumen">
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Ingresó el</span>
        <strong>{fechaCorta(historial.fechaIngreso ?? '')}</strong>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Antigüedad</span>
        <strong>{`${historial.diasComoEmpleado} ${historial.diasComoEmpleado === 1 ? 'día' : 'días'}`}</strong>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Contrato vigente</span>
        {vigente == null ? (
          <Pastilla tono="rojo">Sin contrato vigente</Pastilla>
        ) : (
          <>
            <strong>{tipoDeContrato(vigente.tipo)}</strong>
            <span>{planilla(vigente.planilla).corto}</span>
            <span>{vigente.cargo}</span>
            <span className="personal-suave">{vigencia(vigente)}</span>
            {vigente.venceEnDias != null &&
              (vigente.vencePronto ? (
                <Pastilla tono="ambar">{textoDeVencimiento(vigente.venceEnDias)}</Pastilla>
              ) : (
                <span className="personal-suave">{textoDeVencimiento(vigente.venceEnDias)}</span>
              ))}
          </>
        )}
      </div>
    </div>
  );
}

function DesdeSuIngreso({ fila }: { fila: ResumenDeTrabajador }) {
  const nota = calificacion(fila.calificacion);
  return (
    <div className="personal-resumen">
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Días</span>
        <strong>{`${fila.diasTrabajados} de ${fila.diasProgramados} trabajados`}</strong>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Faltas</span>
        <strong>{`${fila.diasFaltados} ${fila.diasFaltados === 1 ? 'falta' : 'faltas'}`}</strong>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Tardanzas</span>
        <strong>{String(fila.tardanzas)}</strong>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Horas trabajadas · extra</span>
        <strong>{`${duracion(fila.minutosTrabajados)} · ${duracion(fila.minutosExtra)}`}</strong>
      </div>
      <div className="g-tarjeta personal-dato">
        <span className="personal-suave">Calificación</span>
        <Pastilla tono={nota.tono}>{nota.texto}</Pastilla>
      </div>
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

