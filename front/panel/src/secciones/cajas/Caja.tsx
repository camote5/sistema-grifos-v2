import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Pastilla, Tabla, formatoFechaHora } from '@grifo/compartido/ui';
import { useSesion } from '@grifo/compartido/sesion';
import { useState } from 'react';
import { Link, useLocation, useParams } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { Dinero } from '../../componentes/Dinero';
import { etiqueta, textoDeDiferencia } from '../../componentes/texto';
import { useCaja } from '../../consultas/useCaja';
import type { Caja as CajaDeApi } from '../../consultas/useCajas';
import { CerrarCaja } from './CerrarCaja';
import type { AvisoDeCierre } from './CerrarCaja';
import './cajas.css';

/** Vuelve a la lista con la misma búsqueda (estación, pestaña y fecha) con la que se llegó. */
function Volver() {
  const { search } = useLocation();
  return (
    <Link className="g-boton g-boton--secundario caja-volver" to={{ pathname: '/cajas', search }}>
      Volver a las cajas
    </Link>
  );
}

function PastillaDeEstado({ estado }: { estado: string | undefined }) {
  if (estado === 'CERRADO') return <Pastilla tono="gris">Cerrada</Pastilla>;
  if (estado === 'ENTREGADO') return <Pastilla tono="ambar">Entregada, por cerrar</Pastilla>;
  return <Pastilla tono="verde">{estado === 'ABIERTO' ? 'Abierta' : etiqueta(estado)}</Pastilla>;
}

function fecha(iso: string | undefined) {
  return iso === undefined ? '—' : formatoFechaHora(iso);
}

function Importe({ valor }: { valor: number | undefined }) {
  return valor === undefined ? <span>—</span> : <Dinero valor={valor} />;
}

export function Caja() {
  const id = Number(useParams()['id']);
  return Number.isInteger(id) && id > 0 ? <DetalleDeCaja id={id} /> : <NoEncontrada />;
}

function NoEncontrada() {
  return (
    <div className="cajas">
      <CabeceraDePagina titulo="Caja" />
      <section className="g-tarjeta caja-vacia">
        <p>No encontramos esa caja</p>
        <Volver />
      </section>
    </div>
  );
}

function DetalleDeCaja({ id }: { id: number }) {
  const consulta = useCaja(id);
  const { estado: sesion } = useSesion();
  const esAdmin = sesion.tipo === 'activa' && sesion.usuario.rol === 'ADMIN';
  const [aviso, setAviso] = useState<AvisoDeCierre | undefined>();
  const caja = consulta.data;

  if (caja === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) return <NoEncontrada />;
    return (
      <div className="cajas">
        <CabeceraDePagina titulo="Caja" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{consulta.error instanceof ErrorDeApi ? consulta.error.detalle : 'No se pudo cargar la caja'}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
            <Volver />
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }

  const nombre = caja.operadorNombre ?? '';
  const puedeCerrar = esAdmin && caja.estado === 'ENTREGADO';
  const diferencia = textoDeDiferencia(caja.diferencia);

  return (
    <div className="cajas caja">
      <CabeceraDePagina
        titulo={`Caja de ${nombre}`}
        subtitulo={[
          caja.turno ? `Turno ${caja.turno.toLowerCase()}` : null,
          caja.fecha ? caja.fecha.split('-').reverse().join('/') : null,
          caja.abiertoEn ? `abierta el ${formatoFechaHora(caja.abiertoEn)}` : null,
          caja.entregadoEn ? `entregada el ${formatoFechaHora(caja.entregadoEn)}` : null,
          caja.cerradoEn ? `cerrada por ${caja.cerradoPor ?? '—'} el ${formatoFechaHora(caja.cerradoEn)}` : null,
        ]
          .filter(Boolean)
          .join(' · ')}
      >
        <PastillaDeEstado estado={caja.estado} />
      </CabeceraDePagina>

      {/* El aviso del cierre está fuera del formulario: sigue ahí cuando la caja deja de estar entregada. */}
      <div role="status" className="caja-aviso">
        {aviso?.tipo === 'ok' && <p>{aviso.texto}</p>}
      </div>
      {aviso?.tipo === 'error' && (
        <p role="alert" className="caja-aviso caja-aviso--error">
          {aviso.texto}
        </p>
      )}

      <section aria-labelledby="caja-importes" className="g-tarjeta">
        <h2 id="caja-importes" className="g-tarjeta__titulo">
          Importes
        </h2>
        <dl className="caja-datos">
          <div>
            <dt>Ventas</dt>
            <dd>
              <Importe valor={caja.resumen?.total} />
              <span className="caja-datos__nota">
                {caja.resumen?.ventas ?? 0} ventas · {caja.resumen?.anuladas ?? 0} anuladas
              </span>
            </dd>
          </div>
          <div>
            <dt>Monto inicial</dt>
            <dd>
              <Importe valor={caja.montoInicial} />
            </dd>
          </div>
          <div>
            <dt>Efectivo esperado</dt>
            <dd>
              <Importe valor={caja.efectivoEsperado} />
            </dd>
          </div>
          <div>
            <dt>Declarado por el operador</dt>
            <dd>
              <Importe valor={caja.efectivoDeclarado} />
            </dd>
          </div>
          <div>
            <dt>Contado</dt>
            <dd>
              <Importe valor={caja.efectivoContado} />
            </dd>
          </div>
          <div>
            <dt>Diferencia</dt>
            <dd>{diferencia === null ? '—' : <Pastilla tono={diferencia === 'Cuadra' ? 'verde' : diferencia.startsWith('Faltan') ? 'rojo' : 'ambar'}>{diferencia}</Pastilla>}</dd>
          </div>
          {caja.observacion && (
            <div className="caja-datos__ancho">
              <dt>Observación</dt>
              <dd>{caja.observacion}</dd>
            </div>
          )}
        </dl>
      </section>

      <div className="caja-columnas">
        <MediosDePago caja={caja} />
        <section aria-labelledby="caja-terminales" className="g-tarjeta caja-tabla">
          <h2 id="caja-terminales" className="g-tarjeta__titulo">
            Terminales
          </h2>
          <Tabla
            nombre="Terminales donde trabajó"
            filas={caja.terminales ?? []}
            clave={(t) => `${t.terminalId}-${t.desde}`}
            vacio="Sin sesiones registradas"
            columnas={[
              { clave: 'terminal', titulo: 'Terminal', encabezadoDeFila: true, celda: (t) => `${t.codigo} · ${t.nombre}` },
              { clave: 'desde', titulo: 'Desde', celda: (t) => fecha(t.desde) },
              { clave: 'hasta', titulo: 'Hasta', celda: (t) => (t.hasta === undefined ? 'en curso' : fecha(t.hasta)) },
            ]}
          />
        </section>
      </div>

      <section aria-labelledby="caja-movimientos" className="g-tarjeta caja-tabla">
        <h2 id="caja-movimientos" className="g-tarjeta__titulo">
          Movimientos
        </h2>
        <Tabla
          nombre="Movimientos de caja"
          filas={caja.movimientos ?? []}
          clave={(m) => m.id ?? 0}
          vacio="Sin movimientos"
          columnas={[
            { clave: 'hora', titulo: 'Fecha y hora', encabezadoDeFila: true, celda: (m) => fecha(m.fechaHora) },
            { clave: 'tipo', titulo: 'Tipo', celda: (m) => etiqueta(m.tipo) },
            { clave: 'motivo', titulo: 'Motivo', celda: (m) => m.motivo ?? '' },
            { clave: 'monto', titulo: 'Monto', alinear: 'fin', celda: (m) => <Importe valor={m.monto} /> },
          ]}
        />
      </section>

      {puedeCerrar && <CerrarCaja id={id} operadorNombre={nombre} alTerminar={setAviso} />}
      <Volver />
    </div>
  );
}

function MediosDePago({ caja }: { caja: CajaDeApi }) {
  const medios = Object.entries(caja.resumen?.porMedioDePago ?? {});
  return (
    <section aria-labelledby="caja-medios" className="g-tarjeta caja-tabla">
      <h2 id="caja-medios" className="g-tarjeta__titulo">
        Medios de pago
      </h2>
      <Tabla
        nombre="Resumen por medio de pago"
        filas={medios}
        clave={([medio]) => medio}
        vacio="Sin ventas"
        columnas={[
          { clave: 'medio', titulo: 'Medio de pago', encabezadoDeFila: true, celda: ([medio]) => etiqueta(medio) },
          { clave: 'monto', titulo: 'Monto', alinear: 'fin', celda: ([, monto]) => <Dinero valor={monto} /> },
        ]}
      />
      <p className="caja-movimientos">
        Ingresos de caja <Importe valor={caja.resumen?.ingresos} /> · egresos <Importe valor={caja.resumen?.egresos} />
      </p>
    </section>
  );
}
