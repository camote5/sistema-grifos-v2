import { Boton, Campo, Dialogo, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { mensajeDeError } from '../../componentes/Aviso';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { esFechaValida, fechaCorta, lunesDe, sumarDias } from '../../componentes/periodo';
import { SoloAdmin } from '../../componentes/SoloAdmin';
import { hoyEnLima } from '../../componentes/texto';
import { useAccionesDeProgramacion, useProgramacion, useTurnos } from '../../consultas/useProgramacion';
import type { ProgramacionDeTrabajador, Turno } from '../../consultas/useProgramacion';
import './programacion.css';

const diaDeLaSemana = new Intl.DateTimeFormat('es-PE', { weekday: 'short', timeZone: 'UTC' });

/** `2026-11-23` -> `lun 23/11`. */
function encabezadoDeDia(fecha: string): string {
  return `${diaDeLaSemana.format(new Date(`${fecha}T00:00:00Z`))} ${fechaCorta(fecha).slice(0, 5)}`;
}

/** `{06:00:00, 14:00:00}` -> `Mañana 06:00–14:00`; las horas son las que manda la API, recortadas. */
const nombreDeTurno = (t: Turno): string =>
  t.horaInicio == null || t.horaFin == null ? (t.nombre ?? '') : `${t.nombre} ${t.horaInicio.slice(0, 5)}–${t.horaFin.slice(0, 5)}`;

const claveDeCelda = (trabajadorId: number | undefined, fecha: string | undefined) => `${trabajadorId}|${fecha}`;

/** `/programacion?semana=AAAA-MM-DD`: la cuadrícula semanal (lunes a domingo). Solo el administrador. */
export function Programacion() {
  const [parametros] = useSearchParams();
  const semana = parametros.get('semana');
  const lunes = lunesDe(esFechaValida(semana) ? semana : hoyEnLima());
  return (
    <SoloAdmin titulo="Programación de turnos" mensaje="Solo el administrador puede programar los turnos.">
      {/* Cambiar de semana descarta lo que estaba sin guardar. */}
      <Semana key={lunes} lunes={lunes} />
    </SoloAdmin>
  );
}

type Resultado = { texto: string; errores: string[] };

function Semana({ lunes }: { lunes: string }) {
  const domingo = sumarDias(lunes, 6);
  const anterior = sumarDias(lunes, -7);
  const fechas = Array.from({ length: 7 }, (_, i) => sumarDias(lunes, i));
  const programacion = useProgramacion(lunes, domingo);
  const turnos = useTurnos();
  const acciones = useAccionesDeProgramacion();
  // Solo lo que la persona cambió: celda -> turno elegido ('' es descanso).
  const [borradores, setBorradores] = useState<Record<string, string>>({});
  const [motivo, setMotivo] = useState('');
  const [resultado, setResultado] = useState<Resultado | undefined>();
  const [guardando, setGuardando] = useState(false);
  const [copiando, setCopiando] = useState<{ error?: string; pendiente: boolean } | undefined>();

  const filas = programacion.data;
  const original = (turnoId: number | undefined) => (turnoId == null ? '' : String(turnoId));

  const cambios = (filas ?? []).flatMap((fila) =>
    (fila.dias ?? []).flatMap((dia) => {
      const elegido = borradores[claveDeCelda(fila.trabajadorId, dia.fecha)];
      return dia.trabajada || elegido === undefined || elegido === original(dia.turnoId)
        ? []
        : [{ fila, fecha: dia.fecha ?? '', turnoId: elegido }];
    }),
  );

  async function guardar() {
    if (guardando) return;
    if (cambios.length === 0) {
      setResultado({ texto: 'No había cambios que guardar.', errores: [] });
      return;
    }
    setGuardando(true);
    const errores: string[] = [];
    const guardados: string[] = [];
    for (const { fila, fecha, turnoId } of cambios) {
      try {
        await acciones.programar(
          { trabajadorId: fila.trabajadorId ?? 0, fecha, ...(turnoId !== '' && { turnoId: Number(turnoId) }) },
          motivo.trim(),
        );
        guardados.push(claveDeCelda(fila.trabajadorId, fecha));
      } catch (fallo) {
        errores.push(`${fila.nombre}, ${fechaCorta(fecha)}: ${mensajeDeError(fallo, 'No se pudo guardar; inténtalo de nuevo')}`);
      }
    }
    // Hasta que no llega la programación nueva se conserva lo elegido: así la celda no parpadea con el valor viejo.
    await acciones.refrescar();
    setBorradores((previos) => Object.fromEntries(Object.entries(previos).filter(([clave]) => !guardados.includes(clave))));
    setResultado({
      texto: guardados.length === 0 ? '' : `Programación guardada (${guardados.length} ${guardados.length === 1 ? 'día' : 'días'}).`,
      errores,
    });
    // Todo guardado: el motivo no se arrastra al siguiente cambio; con fallos se conserva para reintentar.
    if (errores.length === 0) setMotivo('');
    setGuardando(false);
  }

  async function copiar() {
    if (copiando?.pendiente) return;
    setCopiando({ pendiente: true });
    try {
      await acciones.copiarSemana(lunes);
      setBorradores({});
      setResultado({ texto: 'Se copió la semana anterior (los días ya trabajados o pasados no cambian).', errores: [] });
      setCopiando(undefined);
    } catch (fallo) {
      setCopiando({ pendiente: false, error: mensajeDeError(fallo, 'No se pudo copiar la semana; inténtalo de nuevo') });
    }
  }

  return (
    <div className="programacion">
      <CabeceraDePagina
        titulo="Programación de turnos"
        subtitulo={`Semana del ${fechaCorta(lunes)} al ${fechaCorta(domingo)}. Un día sin turno es descanso; un día ya trabajado no se cambia.`}
      >
        <Link className="g-boton g-boton--secundario programacion-enlace" to={{ search: `?semana=${anterior}` }}>
          ‹ Semana anterior
        </Link>
        <Link className="g-boton g-boton--secundario programacion-enlace" to={{ search: `?semana=${sumarDias(lunes, 7)}` }}>
          Semana siguiente ›
        </Link>
        <Boton disabled={filas === undefined} onClick={() => setCopiando({ pendiente: false })}>
          Copiar semana anterior
        </Boton>
      </CabeceraDePagina>

      <div role="status" className="panel-aviso">
        {resultado?.texto}
      </div>
      {resultado?.errores.map((mensaje) => (
        <p key={mensaje} role="alert" className="panel-aviso panel-aviso--error">
          {mensaje}
        </p>
      ))}
      {(programacion.isError || turnos.isError) && (
        <div role="alert" className="panel-error">
          <p>{mensajeDeError(programacion.error ?? turnos.error, 'No se pudo cargar la programación')}</p>
          <Boton
            onClick={() => {
              void programacion.refetch();
              void turnos.refetch();
            }}
          >
            Reintentar
          </Boton>
        </div>
      )}

      {filas === undefined || turnos.data === undefined ? (
        !programacion.isError && !turnos.isError && <p aria-busy="true">Cargando…</p>
      ) : (
        <form
          className="programacion-formulario"
          aria-label="Programación de la semana"
          noValidate
          onSubmit={(evento) => {
            evento.preventDefault();
            void guardar();
          }}
        >
          <section aria-label="Cuadrícula de turnos" className="g-tarjeta programacion-lista">
            <Tabla
              nombre="Programación semanal"
              filas={filas}
              clave={(f) => f.trabajadorId ?? 0}
              vacio="No hay operadores activos con trabajador."
              columnas={[
                {
                  clave: 'trabajador',
                  titulo: 'Trabajador',
                  encabezadoDeFila: true,
                  celda: (f) => <Link to={`/personal/trabajadores/${f.trabajadorId}/ficha`}>{f.nombre}</Link>,
                },
                ...fechas.map((fecha) => ({
                  clave: fecha,
                  titulo: encabezadoDeDia(fecha),
                  celda: (f: ProgramacionDeTrabajador) => {
                    const dia = f.dias?.find((d) => d.fecha === fecha);
                    if (dia === undefined) return '—';
                    if (dia.trabajada) {
                      return (
                        <div className="programacion-trabajado">
                          <span>{dia.turno ?? 'Descanso'}</span>
                          <Pastilla tono="verde">Ya trabajado</Pastilla>
                        </div>
                      );
                    }
                    return (
                      <select
                        name={`c_${f.trabajadorId}_${fecha}`}
                        aria-label={`${f.nombre}, ${fechaCorta(fecha)}`}
                        disabled={guardando}
                        value={borradores[claveDeCelda(f.trabajadorId, fecha)] ?? original(dia.turnoId)}
                        onChange={(e) => {
                          const elegido = e.target.value;
                          setBorradores((previos) => ({ ...previos, [claveDeCelda(f.trabajadorId, fecha)]: elegido }));
                        }}
                      >
                        <option value="">Descanso</option>
                        {turnos.data.map((t) => (
                          <option key={t.id} value={String(t.id)}>
                            {nombreDeTurno(t)}
                          </option>
                        ))}
                      </select>
                    );
                  },
                })),
              ]}
            />
          </section>
          <div className="g-tarjeta programacion-pie">
            <Campo etiqueta="Motivo (solo para cambiar días pasados, por ejemplo un descanso médico)">
              <input name="motivo" maxLength={200} disabled={guardando} autoComplete="off" placeholder="Descanso médico con certificado" value={motivo} onChange={(e) => setMotivo(e.target.value)} />
            </Campo>
            <Boton type="submit" variante="primario" disabled={guardando}>
              Guardar programación
            </Boton>
          </div>
        </form>
      )}

      <Dialogo abierto={copiando !== undefined} titulo="Copiar la semana anterior" onCerrar={() => setCopiando(undefined)}>
        <div className="panel-eliminar">
          <p>
            {`¿Copiar la programación del ${fechaCorta(anterior)} al ${fechaCorta(sumarDias(anterior, 6))} sobre la semana del ${fechaCorta(lunes)} al ${fechaCorta(domingo)}? Los días ya trabajados o pasados no cambian; los demás se reemplazan.`}
            {cambios.length > 0 && ' Lo que cambiaste sin guardar se descarta.'}
          </p>
          {copiando?.error !== undefined && (
            <p role="alert" className="g-campo__error">
              {copiando.error}
            </p>
          )}
          <div className="panel-eliminar__botones">
            <Boton autoFocus onClick={() => setCopiando(undefined)}>
              Cancelar
            </Boton>
            <Boton variante="primario" disabled={copiando?.pendiente === true} onClick={() => void copiar()}>
              Sí, copiar
            </Boton>
          </div>
        </div>
      </Dialogo>
    </div>
  );
}
