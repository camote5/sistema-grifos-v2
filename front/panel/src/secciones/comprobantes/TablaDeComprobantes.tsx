import { ErrorDeApi } from '@grifo/compartido/api';
import { Boton, Pastilla, Tabla } from '@grifo/compartido/ui';
import { useSesion } from '@grifo/compartido/sesion';
import { useState } from 'react';
import { Dinero } from '../../componentes/Dinero';
import { etiqueta, horaDeLima } from '../../componentes/texto';
import { useDescargar, useReintentar } from '../../consultas/useAccionesDeComprobante';
import type { Comprobante } from '../../consultas/useComprobantes';
import { DialogoAnular } from './DialogoAnular';

type ComprobanteConId = Comprobante & { id: number };

type TablaDeComprobantesProps = {
  filas: Comprobante[];
};

const CODIGO_NOTA_DE_CREDITO = '07';

function tono(estado: string | undefined) {
  if (estado === 'ACEPTADO') return 'verde';
  if (estado === 'OBSERVADO') return 'ambar';
  if (estado === 'RECHAZADO') return 'rojo';
  return 'gris';
}

// Mismas reglas que `Comprobante.enCola()` y `esValidoAnteSunat()` de la API; la API sigue mandando (409/422).
const enCola = (c: Comprobante) => c.estado === 'PENDIENTE' || c.estado === 'ENVIADO';
const validoAnteSunat = (c: Comprobante) => c.estado === 'ACEPTADO' || c.estado === 'OBSERVADO';

// El CDR existe cuando SUNAT ya respondió (la API da 404 «todavía no tiene CDR» antes) o si hay enlace.
const conCdr = (c: Comprobante) =>
  c.estado === 'ACEPTADO' || c.estado === 'OBSERVADO' || c.estado === 'RECHAZADO' || Boolean(c.enlaceCdr);

/** Nota bajo la pastilla de SUNAT: cuándo se reintenta (en cola) o por qué se rechazó. */
function notaDeSunat(c: Comprobante): string | null {
  if (c.proximoIntento && enCola(c)) return `En cola · próximo intento ${horaDeLima(c.proximoIntento)}`;
  if (c.estado === 'RECHAZADO' && (c.codigoRespuesta || c.mensajeRespuesta)) {
    return `Código ${c.codigoRespuesta ?? 's/c'}: ${c.mensajeRespuesta ?? ''}`.trimEnd();
  }
  return null;
}

function mensajeDe(error: unknown, porDefecto: string) {
  return error instanceof ErrorDeApi ? error.detalle : porDefecto;
}

/** Tabla de comprobantes con sus acciones: XML/CDR para ADMIN y DUENO; Reintentar y Anular solo ADMIN. */
export function TablaDeComprobantes({ filas }: TablaDeComprobantesProps) {
  const { estado } = useSesion();
  const esAdmin = estado.tipo === 'activa' && estado.usuario.rol === 'ADMIN';
  const reintentar = useReintentar();
  const descargar = useDescargar();
  const [aAnular, setAAnular] = useState<Comprobante | null>(null);

  const error = reintentar.isError
    ? mensajeDe(reintentar.error, 'No se pudo reintentar el envío')
    : descargar.isError
      ? mensajeDe(descargar.error, 'No se pudo descargar el archivo')
      : null;

  return (
    <>
      {error !== null && (
        <p role="alert" className="comprobantes-error">
          {error}
        </p>
      )}
      <Tabla<ComprobanteConId>
        nombre="Comprobantes"
        // Sin id no hay forma estable de identificar la fila ni de actuar sobre ella: se omite.
        filas={filas.filter((c): c is ComprobanteConId => c.id !== undefined)}
        clave={(c) => c.id}
        vacio="No hay comprobantes con estos filtros"
        columnas={[
          { clave: 'numero', titulo: 'Número', encabezadoDeFila: true, celda: (c) => c.numeroCompleto },
          { clave: 'hora', titulo: 'Hora', celda: (c) => (c.fechaEmision ? horaDeLima(c.fechaEmision) : '') },
          { clave: 'cliente', titulo: 'Cliente', celda: (c) => c.clienteNombre },
          { clave: 'total', titulo: 'Total', alinear: 'fin', celda: (c) => <Dinero valor={c.total} /> },
          {
            clave: 'sunat',
            titulo: 'SUNAT',
            celda: (c) => {
              const nota = notaDeSunat(c);
              return (
                <div className="comprobantes-sunat">
                  <Pastilla tono={tono(c.estado)}>{etiqueta(c.estado)}</Pastilla>
                  {nota !== null && <span className="comprobantes-nota">{nota}</span>}
                </div>
              );
            },
          },
          {
            clave: 'acciones',
            titulo: 'Acciones',
            celda: (c) => {
              const numero = c.numeroCompleto ?? String(c.id);
              return (
                <div className="comprobantes-acciones">
                  {esAdmin && enCola(c) && (
                    <Boton
                      variante="primario"
                      aria-label={`Reintentar ${numero}`}
                      disabled={reintentar.isPending}
                      onClick={() => reintentar.mutate(c.id)}
                    >
                      Reintentar
                    </Boton>
                  )}
                  <Boton
                    aria-label={`XML ${numero}`}
                    disabled={descargar.isPending}
                    onClick={() => descargar.mutate({ id: c.id, numeroCompleto: numero, formato: 'xml' })}
                  >
                    XML
                  </Boton>
                  {conCdr(c) && (
                    <Boton
                      aria-label={`CDR ${numero}`}
                      disabled={descargar.isPending}
                      onClick={() => descargar.mutate({ id: c.id, numeroCompleto: numero, formato: 'cdr' })}
                    >
                      CDR
                    </Boton>
                  )}
                  {esAdmin && validoAnteSunat(c) && c.tipo !== CODIGO_NOTA_DE_CREDITO && (
                    <Boton variante="peligro" aria-label={`Anular ${numero}`} onClick={() => setAAnular(c)}>
                      Anular
                    </Boton>
                  )}
                </div>
              );
            },
          },
        ]}
      />
      <DialogoAnular comprobante={aAnular} onCerrar={() => setAAnular(null)} />
    </>
  );
}
