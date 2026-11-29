import { Boton, Dialogo, formatoSoles, formatoVolumen } from '@grifo/compartido/ui';
import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { RefObject } from 'react';
import { useEnLinea } from '../../componentes/useEnLinea';
import { comoDecimal, normalizarMonto } from '../../consultas/decimal';
import { useCotizacion } from '../../consultas/useCotizacion';
import type { ItemParaCotizar } from '../../consultas/useCotizacion';
import { useDocumento } from '../../consultas/useDocumento';
import type { EnvioDeVenta, VentaPorEnviar } from '../../consultas/useEnvioDeVenta';
import type { Combustible } from '../../consultas/usePanelDeTerminal';
import { AvisoDeEnvio } from './AvisoDeEnvio';
import { DatosDeCredito } from './DatosDeCredito';
import { SeccionDeComprobante } from './Comprobante';
import type { TipoDeComprobante } from './Comprobante';
import { esValida, pulsar } from './entrada';
import type { ModoDeMonto, Tecla } from './entrada';
import { SeccionDeMedioDePago } from './MedioDePago';
import type { MedioDePago } from './MedioDePago';
import { tonoDeInsignia, unidadCorta } from './rotulos';
import { TecladoDeMonto } from './TecladoDeMonto';

type FormularioDeVentaProps = {
  combustibles: Combustible[];
  /** Con la estación bloqueada no se vende. */
  bloqueada: boolean;
  /** El envío vive en la pantalla: la lista de últimas ventas también lo lee. */
  envio: EnvioDeVenta;
  /**
   * El formulario deja aquí su «volver al inicio». El envío lo llama en la misma tarea en que marca la venta como
   * registrada, así no hay un instante con el botón habilitado y los datos de la venta anterior.
   */
  reinicio: RefObject<(() => void) | null>;
  /** «La revisé: no se registró» (abre la confirmación de la pantalla). */
  onRevisada: () => void;
  /** Sube con cada aviso en vivo de precio: la cotización anterior ya no vale. */
  versionDePrecio: number;
};

const ATAJOS = ['50', '100'] as const;

/** Un DNI de boleta es opcional; con número, 8 cifras. Una factura lleva RUC de 11. */
const documentoCompleto = (tipo: TipoDeComprobante, numero: string) => (tipo === 'FACTURA' ? numero.length === 11 : numero.length === 0 || numero.length === 8);

/**
 * La venta (prototipo Main): 01 combustible y manguera, 02 monto con teclado, 03 medio de pago y 04 comprobante.
 * Lo que se escribe viaja como texto; el total, el volumen equivalente y el monto del pago salen de la cotización de
 * la API, nunca de una cuenta en el navegador.
 */
export function FormularioDeVenta({ combustibles, bloqueada, envio, reinicio, onRevisada, versionDePrecio }: FormularioDeVentaProps) {
  const [productoId, setProductoId] = useState<number | null>(null);
  const [mangueraId, setMangueraId] = useState<number | null>(null);
  const [modo, setModo] = useState<ModoDeMonto>('S');
  const [entrada, setEntrada] = useState('');
  const [tanqueLleno, setTanqueLleno] = useState(false);
  const [medio, setMedio] = useState<MedioDePago>('EFECTIVO');
  const [tipo, setTipo] = useState<TipoDeComprobante>('BOLETA');
  const [documento, setDocumento] = useState('');
  const [unidadId, setUnidadId] = useState('');
  const [kilometraje, setKilometraje] = useState('');
  const [nombre, setNombre] = useState('');
  const estadoDeLaVenta = useRef<HTMLElement>(null);

  const enLinea = useEnLinea();
  const combustible = combustibles.find((c) => c.productoId === productoId);
  const unidad = unidadCorta(combustible?.unidad);

  // Monto y cotización.
  const normalizada = esValida(entrada, modo) ? normalizarMonto(entrada, modo === 'S' ? 2 : 3) : null;
  const itemParaCotizar: ItemParaCotizar | null = mangueraId !== null && normalizada !== null ? { mangueraId, modo, entrada: normalizada } : null;
  const cotizacion = useCotizacion(itemParaCotizar, `${versionDePrecio}|${combustible?.precio ?? ''}`);

  // Comprobante y crédito.
  const hayDocumento = documento.length > 0 && documentoCompleto(tipo, documento);
  const consultaDeDocumento = useDocumento(hayDocumento ? documento : '');
  const datos = hayDocumento ? consultaDeDocumento.data : undefined;
  const consulta = {
    estado: !hayDocumento ? ('sin-numero' as const) : consultaDeDocumento.isPending ? ('cargando' as const) : consultaDeDocumento.isError ? ('error' as const) : ('lista' as const),
    datos,
  };
  const puedeCredito = tipo === 'FACTURA' && datos?.valido === true && datos.clienteCreditoId != null && datos.lineaEstado === 'ACTIVA';
  // Si el RUC deja de tener línea, el medio vuelve a efectivo sin que el operador tenga que acordarse.
  const medioEfectivo: MedioDePago = medio === 'CREDITO' && !puedeCredito ? 'EFECTIVO' : medio;
  const conCredito = medioEfectivo === 'CREDITO';
  const unidades = datos?.unidades ?? [];
  // Un DNI que la API no pudo verificar (sin nombre oficial): el operador escribe el nombre del comprobante.
  const pideNombre = tipo === 'BOLETA' && datos?.valido === true && datos.nombre == null;

  const kilometrajeValido = /^\d{1,9}$/.test(kilometraje) && /[1-9]/.test(kilometraje);
  const documentoListo =
    documentoCompleto(tipo, documento) &&
    (documento.length === 0 || (consulta.estado !== 'cargando' && datos?.valido !== false)) &&
    (!pideNombre || nombre.trim() !== '');
  const creditoListo =
    !conCredito || ((datos?.creditoDisponible ?? 0) > 0 && unidades.some((u) => String(u.id) === unidadId) && kilometrajeValido);
  // Con una venta en curso (enviando, por confirmar o sin confirmar) el formulario no se toca: la venta ya salió.
  const tipoDeEnvio = envio.estado.tipo;
  const ocupado = tipoDeEnvio === 'enviando' || tipoDeEnvio === 'por-confirmar' || tipoDeEnvio === 'sin-confirmar';
  const listo = !bloqueada && !ocupado && enLinea && mangueraId !== null && cotizacion.tipo === 'lista' && documentoListo && creditoListo;

  /** Tras registrar la venta: todo vuelve al inicio, menos el combustible y la manguera (el siguiente cliente suele cargar lo mismo). */
  function reiniciar() {
    setModo('S');
    setEntrada('');
    setTanqueLleno(false);
    setMedio('EFECTIVO');
    setTipo('BOLETA');
    setDocumento('');
    setUnidadId('');
    setKilometraje('');
    setNombre('');
  }

  // El envío llama a esta función justo al registrar (ver `reinicio`); siempre la última versión.
  useLayoutEffect(() => {
    reinicio.current = reiniciar;
    return () => {
      reinicio.current = null;
    };
  });

  // Al registrarse, rechazarse o quedar sin confirmar, el foco va al estado de la venta: el botón que lo tenía se deshabilitó.
  const tipoPrevio = useRef(tipoDeEnvio);
  useEffect(() => {
    if (tipoPrevio.current !== tipoDeEnvio && (tipoDeEnvio === 'registrada' || tipoDeEnvio === 'rechazada' || tipoDeEnvio === 'sin-confirmar')) {
      estadoDeLaVenta.current?.focus();
    }
    tipoPrevio.current = tipoDeEnvio;
  }, [tipoDeEnvio]);

  function elegirCombustible(elegido: Combustible) {
    setProductoId(elegido.productoId ?? null);
    setMangueraId(elegido.mangueras?.[0]?.mangueraId ?? null);
  }

  function cambiarModo(nuevo: ModoDeMonto) {
    setModo(nuevo);
    setEntrada('');
    setTanqueLleno(false);
  }

  function escribirTecla(tecla: Tecla) {
    setTanqueLleno(false);
    setEntrada((actual) => pulsar(actual, tecla, modo));
  }

  function elegirAtajo(soles: string) {
    setModo('S');
    setEntrada(soles);
    setTanqueLleno(false);
  }

  function elegirTanqueLleno() {
    setModo('V');
    setEntrada('');
    setTanqueLleno(true);
  }

  function elegirTipo(nuevo: TipoDeComprobante) {
    if (nuevo === tipo) return;
    setTipo(nuevo);
    setDocumento('');
    setUnidadId('');
    setKilometraje('');
    setNombre('');
    if (nuevo === 'BOLETA' && medio === 'CREDITO') setMedio('EFECTIVO');
  }

  function cambiarDocumento(numero: string) {
    setDocumento(numero);
    setUnidadId('');
    setNombre('');
  }

  /** Arma lo que se envía a partir de lo escrito y de la cotización vigente; nada se calcula aquí. */
  function generar() {
    if (!listo || cotizacion.tipo !== 'lista' || normalizada === null || mangueraId === null) return;
    const total = String(cotizacion.cotizacion.total ?? 0);
    const monto = modo === 'S' ? { importe: comoDecimal(normalizada) } : { galones: comoDecimal(normalizada) };
    const venta: VentaPorEnviar = {
      items: [{ mangueraId, ...monto }],
      comprobante: tipo,
      pagos: [{ medio: medioEfectivo, monto: comoDecimal(total) }],
      ...(conCredito
        ? { clienteCreditoId: datos?.clienteCreditoId ?? 0, unidadId: Number(unidadId), kilometraje: Number(kilometraje) }
        : documento.length > 0 && {
            cliente: {
              tipoDocumento: tipo === 'FACTURA' ? 'RUC' : 'DNI',
              numero: documento,
              ...(datos?.nombre != null ? { nombre: datos.nombre } : nombre.trim() !== '' && { nombre: nombre.trim() }),
            },
          }),
    };
    envio.enviar(venta, `${formatoSoles(total)} de ${cotizacion.item.producto ?? (combustible?.nombreCorto ?? combustible?.nombre) ?? ''}`);
  }

  const montoTexto = modo === 'S' ? `S/ ${entrada || '0'}` : `${entrada || '0'} ${unidad}`;
  const equivalente =
    mangueraId === null
      ? 'Elige un combustible'
      : cotizacion.tipo === 'sin-item'
        ? 'Escribe un monto'
        : cotizacion.tipo === 'calculando'
          ? 'Calculando…'
          : cotizacion.tipo === 'error'
            ? cotizacion.mensaje
            : modo === 'S'
              ? formatoVolumen(String(cotizacion.item.galones ?? 0), cotizacion.item.unidad ?? '')
              : formatoSoles(String(cotizacion.item.importe ?? 0));
  const total = cotizacion.tipo === 'lista' ? formatoSoles(String(cotizacion.cotizacion.total ?? 0)) : null;

  const registrada = envio.estado.tipo === 'registrada' ? envio.estado.venta : null;
  const sinStock = combustible?.mangueras?.find((m) => m.mangueraId === mangueraId)?.sinStock === true;

  return (
    <div className="t-formulario">
      <section aria-label="Estado de la venta" tabIndex={-1} ref={estadoDeLaVenta} className="t-avisos">
        <AvisoDeEnvio estado={envio.estado} sinConexion={!enLinea} onReintentar={envio.reintentar} onRevisada={onRevisada} />
        <p role="status" aria-live="polite" className="t-resultado">
          {registrada !== null && `Venta registrada · ${registrada.comprobante?.numeroCompleto ?? `N.º ${registrada.id}`} · ${formatoSoles(String(registrada.total ?? 0))}`}
        </p>
      </section>
      <fieldset disabled={ocupado} className="t-formulario__campos">
      <section aria-labelledby="paso-combustible">
        <div className="t-combustible__cabeza">
          <h2 id="paso-combustible" className="t-paso t-paso--sola">01 · Combustible</h2>
          {combustible !== undefined && (
            <div className="t-mangueras">
              <span className="t-mangueras__rotulo">Manguera</span>
              {(combustible.mangueras ?? []).map((m) => (
                <button key={m.mangueraId} type="button" className="t-chip" aria-pressed={m.mangueraId === mangueraId} onClick={() => setMangueraId(m.mangueraId ?? null)}>
                  Manguera {m.numero} · {m.surtidor}
                </button>
              ))}
            </div>
          )}
        </div>
        <div className="t-combustibles">
          {combustibles.map((c) => {
            const nombre = c.nombreCorto ?? c.nombre;
            return (
              <button key={c.productoId} type="button" className="t-combustible" aria-pressed={c.productoId === productoId} onClick={() => elegirCombustible(c)}>
                <span className={`t-insignia t-insignia--${tonoDeInsignia(nombre)}`} aria-hidden="true">{(nombre ?? '?').charAt(0).toUpperCase()}</span>
                <span className="t-combustible__texto">
                  <span className="t-combustible__nombre">{nombre}</span>
                  <span className="t-combustible__precio">{formatoSoles(String(c.precio ?? 0))} / {unidadCorta(c.unidad)}</span>
                </span>
              </button>
            );
          })}
        </div>
        {/* Solo avisa: el stock es teórico y la venta se registra igual (docs/v2/backend.md, 4.26). */}
        {sinStock && (
          <p role="status" className="t-aviso t-aviso--ambar">
            Según el sistema este tanque está sin stock. Puedes vender; avisa al administrador.
          </p>
        )}
      </section>

      <div className="t-monto">
        <section aria-labelledby="paso-monto" className="t-monto__panel">
          <div className="t-monto__cabeza">
            <h2 id="paso-monto" className="t-paso t-paso--sola">02 · Monto</h2>
            <div role="group" aria-label="Vender por" className="t-segmentos">
              <button type="button" aria-pressed={modo === 'S'} onClick={() => cambiarModo('S')}>S/</button>
              <button type="button" aria-pressed={modo === 'V'} onClick={() => cambiarModo('V')}>Volumen</button>
            </div>
          </div>
          <output aria-label="Monto" className="t-monto__importe">{montoTexto}</output>
          {tanqueLleno && <p className="t-monto__aviso">Escribe lo que marcó el surtidor</p>}
          <div className="t-monto__equivale">
            <span>Equivale a</span>
            <strong>{equivalente}</strong>
          </div>
          <div className="t-atajos">
            {ATAJOS.map((soles) => (
              <button key={soles} type="button" className="t-atajo" onClick={() => elegirAtajo(soles)}>S/ {soles}</button>
            ))}
            <button type="button" className="t-atajo" onClick={elegirTanqueLleno}>Tanque lleno</button>
          </div>
        </section>
        <TecladoDeMonto activo={!bloqueada && !ocupado} onTecla={escribirTecla} onConfirmar={generar} />
      </div>

      <div className="t-pago-comprobante">
        <div className="t-pago-comprobante__pago">
          <SeccionDeMedioDePago medio={medioEfectivo} onMedio={setMedio} puedeCredito={puedeCredito} />
          {conCredito && datos !== undefined && (
            <DatosDeCredito cliente={datos} unidadId={unidadId} onUnidad={setUnidadId} kilometraje={kilometraje} onKilometraje={setKilometraje} />
          )}
        </div>
        <SeccionDeComprobante tipo={tipo} onTipo={elegirTipo} documento={documento} onDocumento={cambiarDocumento} consulta={consulta} nombre={nombre} onNombre={setNombre} />
      </div>
      </fieldset>

      {/* Esc y «No, cancelar» hacen lo mismo: la venta no se registra y lo escrito se queda. */}
      <Dialogo abierto={envio.estado.tipo === 'parecida'} titulo="Venta parecida" onCerrar={envio.cancelarParecida}>
        {envio.estado.tipo === 'parecida' && (
          <>
            <p>
              Hace {envio.estado.parecida.haceSegundos} s registraste una venta igual (
              {envio.estado.parecida.comprobante !== null && `${envio.estado.parecida.comprobante}, `}
              {formatoSoles(String(envio.estado.parecida.total))}). ¿Es otra venta?
            </p>
            <div className="t-dialogo__acciones">
              <Boton onClick={envio.cancelarParecida}>No, cancelar</Boton>
              <Boton variante="primario" onClick={envio.confirmarParecida}>Sí, registrar</Boton>
            </div>
          </>
        )}
      </Dialogo>

      <button type="button" className="t-generar" disabled={!listo} onClick={generar}>
        <span>{total === null ? 'Generar venta' : `Generar venta · ${total}`}</span>
        <span aria-hidden="true">→</span>
      </button>
    </div>
  );
}
