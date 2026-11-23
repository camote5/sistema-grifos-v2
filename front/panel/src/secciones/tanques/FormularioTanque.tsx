import { ErrorDeApi } from '@grifo/compartido/api';
import { useSesion } from '@grifo/compartido/sesion';
import { Boton, Campo, Pastilla, Tabla, formatoVolumen } from '@grifo/compartido/ui';
import { useState } from 'react';
import type { SyntheticEvent } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router';
import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { ZonaDeAviso, mensajeDeError, operar } from '../../componentes/Aviso';
import type { Aviso } from '../../componentes/Aviso';
import { BotonEliminar } from '../../componentes/BotonEliminar';
import { decimal, simboloDeUnidad } from '../../componentes/texto';
import { useCampoEditable } from '../../componentes/useCampoEditable';
import { useEstacionElegida } from '../../consultas/useEstacionElegida';
import { useAccionesDeTanques, useCombustibles, useTanque } from '../../consultas/useTanques';
import type { Tanque } from '../../consultas/useTanques';
import { MENSAJE_DE_NIVELES, mismoNivel, nivelComoTexto, validarNivel, validarNiveles } from './niveles';
import './tanques.css';

const CODIGO_VALIDO = /^[A-Za-z0-9-]+$/;
const MENSAJE_CODIGO = 'Solo letras, números y guion.';

function Volver() {
  const { search } = useLocation();
  return (
    <Link className="g-boton g-boton--secundario tanques-volver" to={{ pathname: '/tanques', search }}>
      Volver a los tanques
    </Link>
  );
}

/** `/tanques/nuevo` (sin id) registra; `/tanques/:id` edita. Escribir es solo del administrador. */
export function FormularioTanque() {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const { id } = useParams();
  const numero = id === undefined ? undefined : Number(id);

  if (!esAdmin) {
    return (
      <div className="tanques">
        <CabeceraDePagina titulo="Tanque" />
        <section className="g-tarjeta tanques-vacio">
          <p>Solo el administrador puede registrar o editar tanques.</p>
          <Volver />
        </section>
      </div>
    );
  }
  if (numero === undefined) return <PaginaDelTanque />;
  if (!Number.isInteger(numero) || numero <= 0) return <NoEncontrado />;
  return <EditarTanque id={numero} />;
}

function NoEncontrado() {
  return (
    <div className="tanques">
      <CabeceraDePagina titulo="Tanque" />
      <section className="g-tarjeta tanques-vacio">
        <p>No encontramos ese tanque</p>
        <Volver />
      </section>
    </div>
  );
}

function EditarTanque({ id }: { id: number }) {
  const consulta = useTanque(id);
  if (consulta.data === undefined) {
    if (consulta.error instanceof ErrorDeApi && consulta.error.estado === 404) return <NoEncontrado />;
    return (
      <div className="tanques">
        <CabeceraDePagina titulo="Tanque" />
        {consulta.isError ? (
          <div role="alert" className="panel-error">
            <p>{mensajeDeError(consulta.error, 'No se pudo cargar el tanque')}</p>
            <Boton onClick={() => void consulta.refetch()}>Reintentar</Boton>
            <Volver />
          </div>
        ) : (
          <p aria-busy="true">Cargando…</p>
        )}
      </div>
    );
  }
  return <PaginaDelTanque tanque={consulta.data} />;
}

/** Registrado hace menos de una hora: el formulario ofrece corregir código, combustible y capacidad. La API decide. */
function esReciente(tanque: Tanque): boolean {
  return tanque.creadoEn != null && Date.now() - new Date(tanque.creadoEn).getTime() < 60 * 60 * 1000;
}

type Errores = Partial<Record<'codigo' | 'producto' | 'capacidad' | 'minimo' | 'critico' | 'ramales', string | undefined>>;

function PaginaDelTanque({ tanque }: { tanque?: Tanque }) {
  const navegar = useNavigate();
  const { search } = useLocation();
  const { estacionId } = useEstacionElegida();
  const combustibles = useCombustibles();
  const acciones = useAccionesDeTanques();
  const [aviso, setAviso] = useState<Aviso | undefined>();
  const [errorDeApi, setErrorDeApi] = useState<string | undefined>();
  const [errores, setErrores] = useState<Errores>({});

  const corregible = tanque === undefined || esReciente(tanque);
  const ramalesActivos = tanque?.ramales?.filter((r) => r.activo).length ?? 0;
  // Cada campo sigue a los datos del tanque hasta que se edita: tras retirar un ramal o si otro administrador
  // cambia algo, el formulario no conserva el valor viejo (y «Guardar» no lo reenvía como si fuera un cambio).
  const [codigo, setCodigo] = useCampoEditable(tanque?.codigo ?? '');
  const [productoId, setProductoId] = useCampoEditable(tanque?.productoId == null ? '' : String(tanque.productoId));
  const [capacidad, setCapacidad] = useCampoEditable(decimal(tanque?.capacidadGal) ?? '');
  const [minimo, setMinimo] = useCampoEditable(decimal(tanque?.nivelMinimoGal) ?? '');
  const [critico, setCritico] = useCampoEditable(decimal(tanque?.nivelCriticoGal) ?? '');
  const [activo, setActivo] = useCampoEditable(tanque?.activo ?? true);
  const [ramales, setRamales] = useCampoEditable(tanque === undefined ? '1' : String(ramalesActivos));
  // La API no cambia el combustible de un tanque que ya tiene ramales (aunque estén retirados).
  const combustibleEditable = tanque === undefined || (tanque.ramales ?? []).length === 0;

  // Las opciones son los combustibles activos; si el del tanque ya no lo está se conserva para no perderlo.
  const opciones = [...(combustibles.data ?? [])];
  if (tanque?.productoId != null && !opciones.some((p) => p.id === tanque.productoId)) {
    opciones.unshift({
      id: tanque.productoId,
      ...(tanque.productoCodigo != null && { codigo: tanque.productoCodigo }),
      ...(tanque.productoNombre != null && { nombre: tanque.productoNombre }),
      ...(tanque.unidad != null && { unidad: tanque.unidad }),
    });
  }
  const elegido = opciones.find((p) => String(p.id) === productoId);
  const unidad = simboloDeUnidad(corregible ? elegido?.unidad : tanque?.unidad);

  async function enviar(evento: SyntheticEvent) {
    evento.preventDefault();
    if (acciones.crear.isPending || acciones.actualizar.isPending) return;
    setErrorDeApi(undefined);
    const encontrados: Errores = {
      ...(corregible && !CODIGO_VALIDO.test(codigo.trim()) && { codigo: MENSAJE_CODIGO }),
      ...(corregible && elegido === undefined && { producto: 'Elige un combustible' }),
      ...(corregible && { capacidad: validarNivel(capacidad, 'la capacidad') ?? undefined }),
      minimo: validarNivel(minimo, 'el nivel mínimo') ?? undefined,
      critico: validarNivel(critico, 'el nivel crítico') ?? undefined,
    };
    const nRamales = Number(ramales);
    if (!/^\d{1,2}$/.test(ramales.trim()) || nRamales < 1 || nRamales > 12) {
      encontrados.ramales = 'Entre 1 y 12 ramales';
    } else if (tanque !== undefined && nRamales < ramalesActivos) {
      encontrados.ramales = 'Para quitar un ramal, retíralo de la tabla mientras esté libre.';
    }
    const limpios = Object.fromEntries(Object.entries(encontrados).filter(([, mensaje]) => mensaje !== undefined)) as Errores;
    setErrores(limpios);
    if (Object.keys(limpios).length > 0) return;
    // Los formatos están bien: la regla crítico < mínimo < capacidad se revisa antes de enviar (la repite la API).
    const capacidadFinal = corregible ? capacidad : (decimal(tanque?.capacidadGal) ?? '');
    const regla = validarNiveles(capacidadFinal, minimo, critico);
    if (regla !== null) {
      setErrorDeApi(regla);
      return;
    }

    try {
      if (tanque === undefined) {
        const creado = await acciones.crear.mutateAsync({
          estacionId: estacionId ?? 0,
          codigo: codigo.trim(),
          productoId: Number(productoId),
          capacidad: nivelComoTexto(capacidad),
          minimo: nivelComoTexto(minimo),
          critico: nivelComoTexto(critico),
          activo: true,
          ramales: nRamales,
        });
        navegar({ pathname: '/tanques', search }, { state: { aviso: `Tanque ${creado.codigo ?? codigo.trim()} registrado.` } });
      } else {
        const actual = decimal(tanque.capacidadGal) ?? '';
        await acciones.actualizar.mutateAsync({
          id: tanque.id ?? 0,
          minimo: nivelComoTexto(minimo),
          critico: nivelComoTexto(critico),
          activo,
          // Solo viaja lo que cambió: sin cambios la API no aplica la regla de corrección (4.11).
          ...(corregible && codigo.trim() !== tanque.codigo && { codigo: codigo.trim() }),
          ...(corregible && combustibleEditable && Number(productoId) !== tanque.productoId && { productoId: Number(productoId) }),
          ...(corregible && !mismoNivel(capacidad, actual) && { capacidad: nivelComoTexto(capacidad) }),
          ...(nRamales !== ramalesActivos && { ramales: nRamales }),
        });
        navegar({ pathname: '/tanques', search }, { state: { aviso: `Tanque ${tanque.codigo} actualizado.` } });
      }
    } catch (fallo) {
      setErrorDeApi(mensajeDeError(fallo, 'No se pudo guardar el tanque; inténtalo de nuevo'));
    }
  }

  const titulo = tanque === undefined ? 'Nuevo tanque' : `Tanque ${tanque.codigo}`;
  const pendiente = acciones.crear.isPending || acciones.actualizar.isPending;
  const campoDeNivel = (
    nombre: 'capacidad' | 'minimo' | 'critico',
    etiqueta: string,
    valor: string,
    fijar: (texto: string) => void,
  ) => (
    <Campo etiqueta={`${etiqueta} (${unidad})`} {...(errores[nombre] !== undefined && { error: errores[nombre] })}>
      <input
        name={nombre}
        inputMode="decimal"
        autoComplete="off"
        value={valor}
        onChange={(e) => {
          fijar(e.target.value);
          setErrores((previos) => ({ ...previos, [nombre]: undefined }));
        }}
      />
    </Campo>
  );

  return (
    <div className="tanques">
      <CabeceraDePagina
        titulo={titulo}
        subtitulo={
          tanque === undefined
            ? undefined
            : `${tanque.productoNombre} · capacidad ${formatoVolumen(decimal(tanque.capacidadGal) ?? '0', tanque.unidad ?? 'GAL')}`
        }
      />
      <ZonaDeAviso aviso={aviso} />
      <form className="g-tarjeta tanques-formulario" aria-label={titulo} noValidate onSubmit={(e) => void enviar(e)}>
        {tanque !== undefined && (
          <p className="tanques-ayuda">
            {corregible
              ? 'Registrado hace menos de una hora: mientras no tenga movimientos se pueden corregir el código, el combustible y la capacidad, o eliminarlo.'
              : 'La capacidad y el combustible no se editan.'}
          </p>
        )}
        <div className="tanques-campos">
          {corregible && (
            <>
              <Campo etiqueta="Código" {...(errores.codigo !== undefined && { error: errores.codigo })}>
                <input
                  name="codigo"
                  maxLength={20}
                  autoComplete="off"
                  autoCapitalize="none"
                  spellCheck={false}
                  value={codigo}
                  onChange={(e) => {
                    setCodigo(e.target.value);
                    setErrores((previos) => ({ ...previos, codigo: undefined }));
                  }}
                />
              </Campo>
              {combustibleEditable && (
                <Campo etiqueta="Combustible" {...(errores.producto !== undefined && { error: errores.producto })}>
                  <select
                    name="producto"
                    value={productoId}
                    onChange={(e) => {
                      setProductoId(e.target.value);
                      setErrores((previos) => ({ ...previos, producto: undefined }));
                    }}
                  >
                    {(tanque === undefined || elegido === undefined) && <option value="">Elige un combustible</option>}
                    {opciones.map((p) => (
                      <option key={p.id} value={String(p.id)}>
                        {`${p.codigo} · ${p.nombre} (${simboloDeUnidad(p.unidad)})`}
                      </option>
                    ))}
                  </select>
                </Campo>
              )}
              {campoDeNivel('capacidad', 'Capacidad', capacidad, setCapacidad)}
            </>
          )}
          {campoDeNivel('minimo', 'Nivel mínimo', minimo, setMinimo)}
          {campoDeNivel('critico', 'Nivel crítico', critico, setCritico)}
          <Campo
            etiqueta={tanque === undefined ? 'Ramales (salidas del tanque)' : 'Ramales activos'}
            {...(errores.ramales !== undefined && { error: errores.ramales })}
          >
            <input
              name="ramales"
              inputMode="numeric"
              autoComplete="off"
              value={ramales}
              onChange={(e) => {
                setRamales(e.target.value);
                setErrores((previos) => ({ ...previos, ramales: undefined }));
              }}
            />
          </Campo>
          {tanque !== undefined && (
            <label className="tanques-activo">
              <input type="checkbox" name="activo" checked={activo} onChange={(e) => setActivo(e.target.checked)} />
              Activo
            </label>
          )}
        </div>
        <p className="tanques-ayuda">{MENSAJE_DE_NIVELES}</p>
        {errorDeApi !== undefined && (
          <p role="alert" className="g-campo__error">
            {errorDeApi}
          </p>
        )}
        <div className="tanques-botones">
          <Boton type="submit" variante="primario" disabled={pendiente || (tanque === undefined && estacionId === undefined)}>
            {tanque === undefined ? 'Registrar tanque' : 'Guardar'}
          </Boton>
          <Volver />
        </div>
      </form>

      {tanque !== undefined && (
        <section aria-labelledby="tanque-ramales" className="g-tarjeta tanques-ramales">
          <h2 id="tanque-ramales" className="g-tarjeta__titulo">
            Ramales
          </h2>
          <p className="tanques-ayuda">
            Cada ramal alimenta una sola manguera. Para quitar uno, retíralo mientras esté libre: su código no se vuelve a usar.
          </p>
          <Tabla
            nombre="Ramales del tanque"
            filas={tanque.ramales ?? []}
            clave={(r) => r.id ?? 0}
            vacio="Este tanque no tiene ramales."
            columnas={[
              { clave: 'ramal', titulo: 'Ramal', encabezadoDeFila: true, celda: (r) => r.codigo },
              { clave: 'alimenta', titulo: 'Alimenta', celda: (r) => r.mangueraCodigo ?? 'Libre' },
              {
                clave: 'estado',
                titulo: 'Estado',
                celda: (r) => <Pastilla tono={r.activo ? 'verde' : 'gris'}>{r.activo ? 'Activo' : 'Retirado'}</Pastilla>,
              },
              {
                clave: 'acciones',
                titulo: 'Acciones',
                celda: (r) =>
                  r.activo && !r.mangueraCodigo ? (
                    <Boton
                      variante="peligro"
                      disabled={acciones.retirarRamal.isPending}
                      aria-label={`Retirar ${r.codigo}`}
                      onClick={() =>
                        void operar(
                          () => acciones.retirarRamal.mutateAsync({ tanqueId: tanque.id ?? 0, ramalId: r.id ?? 0 }),
                          'Ramal retirado.',
                          setAviso,
                        )
                      }
                    >
                      Retirar
                    </Boton>
                  ) : null,
              },
            ]}
          />
        </section>
      )}

      {tanque !== undefined && (
        <section aria-label="Eliminar el tanque" className="g-tarjeta tanques-eliminar">
          <p className="tanques-ayuda">Solo se puede eliminar en la primera hora y sin movimientos; si no, la API dirá por qué.</p>
          <BotonEliminar
            codigo={tanque.codigo ?? ''}
            que={`el tanque ${tanque.codigo}`}
            deshabilitado={pendiente}
            eliminar={() =>
              acciones.eliminar
                .mutateAsync(tanque.id ?? 0)
                .then(() => navegar({ pathname: '/tanques', search }, { state: { aviso: 'Tanque eliminado.' } }))
            }
          />
        </section>
      )}
    </div>
  );
}
