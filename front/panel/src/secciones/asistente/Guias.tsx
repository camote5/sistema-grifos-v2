import type { BloqueDeRespuesta, SugerenciaDelAsistente } from '@grifo/compartido/api';
import type { ReactNode } from 'react';
import { Link } from 'react-router';

/** El área del menú de cada sección del panel: así se agrupan las guías, igual que en el menú. */
const AREA_DE_LA_SECCION: Record<string, string> = {
  cajas: 'Operación',
  comprobantes: 'Operación',
  tanques: 'Operación',
  combustibles: 'Operación',
  solicitudes: 'Equipos',
  terminales: 'Equipos',
  estaciones: 'Equipos',
  programacion: 'Personas',
  personal: 'Personas',
  reportes: 'Análisis',
};
const ORDEN_DE_LAS_AREAS = ['Operación', 'Equipos', 'Personas', 'Análisis', 'Otras guías'];
const TONO_DEL_AREA: Record<string, string> = { Operación: 'azul', Equipos: 'verde', Personas: 'ambar', Análisis: 'gris', 'Otras guías': 'gris' };

/** El dibujo de cada guía (trazos de 24×24, sin relleno). Una guía que este panel no conoce lleva el genérico. */
const TRAZOS: Record<string, ReactNode> = {
  cerrar_caja: (
    <>
      <rect x="3" y="6" width="18" height="13" rx="2" />
      <path d="M3 10h18M8 15h3" />
    </>
  ),
  aprobar_ingreso: <path d="M5 12l4 4L19 7" />,
  activar_equipo: (
    <>
      <rect x="5" y="3" width="14" height="18" rx="2" />
      <path d="M11 17h2" />
    </>
  ),
  sacar_operador: <path d="M15 4h4v16h-4M10 8l-4 4 4 4M6 12h9" />,
  programar_turnos: (
    <>
      <rect x="3" y="5" width="18" height="16" rx="2" />
      <path d="M3 10h18M8 3v4M16 3v4" />
    </>
  ),
  nuevo_trabajador: (
    <>
      <circle cx="10" cy="8" r="4" />
      <path d="M3 21c0-4 3-6 7-6s7 2 7 6M19 8v6M16 11h6" />
    </>
  ),
  descargar_reporte: <path d="M12 4v11M7 11l5 5 5-5M5 20h14" />,
  cambiar_precio: <path d="M12 3v18M16 7H10a3 3 0 0 0 0 6h4a3 3 0 0 1 0 6H7" />,
  bloquear_estacion: (
    <>
      <rect x="5" y="11" width="14" height="10" rx="2" />
      <path d="M8 11V7a4 4 0 0 1 8 0v4" />
    </>
  ),
};
const TRAZO_GENERICO = (
  <>
    <circle cx="12" cy="12" r="9" />
    <path d="M12 8v5M12 16.5v.5" />
  </>
);

function Icono({ guia, area }: { guia: string; area: string }) {
  return (
    <span className={`asistente-guia__icono asistente-guia__icono--${TONO_DEL_AREA[area] ?? 'gris'}`} aria-hidden="true">
      <svg viewBox="0 0 24 24" width="21" height="21" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        {TRAZOS[guia] ?? TRAZO_GENERICO}
      </svg>
    </span>
  );
}

const areaDe = (destino: string | undefined) => (destino !== undefined ? (AREA_DE_LA_SECCION[destino] ?? 'Otras guías') : 'Otras guías');

/** Las sugerencias son la lista de guías del tutorial: todas dicen qué guía son. */
export function esListaDeGuias(sugerencias: ReadonlyArray<SugerenciaDelAsistente> | undefined): sugerencias is ReadonlyArray<SugerenciaDelAsistente & { guia: string }> {
  return sugerencias !== undefined && sugerencias.length > 0 && sugerencias.every((s) => typeof s.guia === 'string');
}

type ListaDeGuiasProps = {
  guias: ReadonlyArray<SugerenciaDelAsistente & { guia: string }>;
  /** El nombre del menú de una sección («Turnos y cajas»), o `undefined` si este panel no la conoce. */
  nombreDeSeccion: (destino: string | undefined) => string | undefined;
  deshabilitado: boolean;
  alElegir: (pregunta: string) => void;
};

/**
 * La lista de guías como tarjetas, agrupadas por el área del menú de su sección (backend 4.31). Cada tarjeta es un
 * botón que se llama como la guía; debajo dice a qué pantalla lleva y cuántos pasos tiene.
 */
export function ListaDeGuias({ guias, nombreDeSeccion, deshabilitado, alElegir }: ListaDeGuiasProps) {
  const areas = ORDEN_DE_LAS_AREAS.map((area) => ({ area, suyas: guias.filter((g) => areaDe(g.destino) === area) })).filter((a) => a.suyas.length > 0);
  return (
    <div className="asistente-guias">
      {areas.map(({ area, suyas }) => (
        <section key={area} className="asistente-guias__area" aria-label={area}>
          <p className="asistente-guias__titulo">{area}</p>
          {suyas.map((g) => {
            const detalle = [nombreDeSeccion(g.destino), g.pasos !== undefined ? `${g.pasos} pasos` : undefined].filter((x) => x !== undefined).join(' · ');
            return (
              <button key={g.guia} type="button" className="asistente-guia-tarjeta" aria-label={g.texto} title={detalle} disabled={deshabilitado} onClick={() => alElegir(g.pregunta)}>
                <Icono guia={g.guia} area={area} />
                <span className="asistente-guia-tarjeta__texto">
                  <span className="asistente-guia-tarjeta__nombre">{g.texto}</span>
                  {detalle !== '' && <span className="asistente-guia-tarjeta__detalle">{detalle}</span>}
                </span>
                <span className="asistente-guia-tarjeta__flecha" aria-hidden="true">
                  ›
                </span>
              </button>
            );
          })}
        </section>
      ))}
    </div>
  );
}

const PASO = /^(\d+)\.\s+/;
const ROTULO = /«([^»]+)»/g;

/** El texto de un paso: lo que va entre «» es el nombre de un botón o de una pantalla, y se pinta como rótulo. */
function ConRotulos({ texto }: { texto: string }) {
  const partes: ReactNode[] = [];
  let desde = 0;
  for (const hallado of texto.matchAll(ROTULO)) {
    if (hallado.index > desde) partes.push(texto.slice(desde, hallado.index));
    partes.push(
      <span key={hallado.index} className="asistente-rotulo">
        {hallado[1]}
      </span>,
    );
    desde = hallado.index + hallado[0].length;
  }
  if (desde < texto.length) partes.push(texto.slice(desde));
  return <>{partes}</>;
}

type GuiaAbiertaProps = {
  guia: string;
  bloque: BloqueDeRespuesta;
  /** El destino ya resuelto: el rótulo del enlace («Ir a Turnos y cajas») y su ruta. */
  destino: { texto: string; a: string } | undefined;
  /** La sección de la guía como la envía el asistente (`cajas`) y su nombre en el menú («Turnos y cajas»). */
  seccion: string | undefined;
  nombreDeLaSeccion: string | undefined;
  /** Los demás botones de la respuesta («Ver otras guías»). */
  children?: ReactNode;
};

/**
 * Una guía abierta: su icono y su título, cuántos pasos tiene y de qué pantalla es, los pasos en una línea de tiempo
 * numerada, la nota en un recuadro y «Ir a …» como acción principal. El texto es el que escribió el asistente.
 */
export function GuiaAbierta({ guia, bloque, destino, seccion, nombreDeLaSeccion, children }: GuiaAbiertaProps) {
  const pasos = bloque.grupos.flatMap((g) => g.renglones).map((r) => r.replace(PASO, ''));
  const area = areaDe(seccion);
  return (
    <div className="asistente-guia">
      <div className="asistente-guia__cabecera">
        <Icono guia={guia} area={area} />
        <div>
          <p className="asistente-bloque__titulo">{bloque.titulo}</p>
          <p className="asistente-guia__datos">
            <span className="asistente-guia__dato">{`${pasos.length} pasos`}</span>
            {nombreDeLaSeccion !== undefined && <span className="asistente-guia__dato">{nombreDeLaSeccion}</span>}
          </p>
        </div>
      </div>
      <ol className="asistente-guia__pasos">
        {pasos.map((paso, k) => (
          <li key={k}>
            <span>
              <ConRotulos texto={paso} />
            </span>
          </li>
        ))}
      </ol>
      {bloque.nota !== null && <p className="asistente-guia__nota">{bloque.nota}</p>}
      <div className="asistente-burbuja__seguir">
        {destino !== undefined && (
          <Link className="g-boton g-boton--primario" to={destino.a}>
            {destino.texto}
            <span aria-hidden="true"> →</span>
          </Link>
        )}
        {children}
      </div>
    </div>
  );
}
