import type { PendienteDelAsistente } from '@grifo/compartido/api';
import { Link } from 'react-router';
import { usePendientes } from '../../consultas/usePendientes';
import { destinoDeAviso } from './Conversacion';

/** Cuántos se muestran; de los demás se dice cuántos son («y 2 más»). El encabezado siempre dice el total. */
const VISIBLES = 5;

/** El texto de una fila: el título, la sede (solo en el centro) y el detalle; la flecha es un adorno. */
function Fila({ pendiente }: { pendiente: PendienteDelAsistente }) {
  const destino = destinoDeAviso(pendiente.destino ?? undefined);
  const contenido = (
    <>
      <span className="asistente-pendientes__texto">
        {/* Los espacios separan las partes en el nombre accesible del enlace; a la vista cada una va en su renglón. */}
        <span className="asistente-pendientes__nombre">{pendiente.titulo}</span>{' '}
        {pendiente.sedeNombre != null && <span className="asistente-pendientes__sede">{pendiente.sedeNombre} </span>}
        <span className="asistente-pendientes__detalle">{pendiente.detalle}</span>
      </span>
      {destino !== undefined && (
        <span aria-hidden="true" className="asistente-pendientes__flecha">
          →
        </span>
      )}
    </>
  );
  // Una sección que este panel no conoce (un asistente más nuevo) se lee igual, sin enlace.
  return destino === undefined ? (
    <span className="asistente-pendientes__enlace" title={pendiente.detalle}>
      {contenido}
    </span>
  ) : (
    <Link className="asistente-pendientes__enlace" to={destino.a} title={pendiente.detalle}>
      {contenido}
    </Link>
  );
}

/**
 * «Pendientes»: lo que sigue sin resolver, por prioridad, fijo sobre la conversación de PetroIA (backend 4.28). Cada
 * fila lleva a la sección donde se atiende. No hay cómo descartar un pendiente: sale de la lista cuando el problema se
 * resuelve. Sin pendientes, o si la consulta falla, no dibuja nada.
 */
export function Pendientes() {
  const datos = usePendientes();
  if (datos === undefined || datos.pendientes.length === 0) return null;
  const visibles = datos.pendientes.slice(0, VISIBLES);
  const resto = datos.pendientes.length - visibles.length;
  return (
    <section aria-label="Pendientes" className="asistente-pendientes">
      <h2 className="asistente-pendientes__titulo">{`Pendientes (${datos.pendientes.length})`}</h2>
      {/* El número de orden es la prioridad: lo pone la lista ordenada, no depende del color. */}
      <ol className="asistente-pendientes__lista">
        {visibles.map((pendiente) => (
          <li key={pendiente.clave} className={`asistente-pendientes__fila${pendiente.prioridad === 1 ? ' asistente-pendientes__fila--alerta' : ''}`}>
            <Fila pendiente={pendiente} />
          </li>
        ))}
      </ol>
      {resto > 0 && <p className="asistente-pendientes__resto">{`y ${resto} más`}</p>}
    </section>
  );
}
