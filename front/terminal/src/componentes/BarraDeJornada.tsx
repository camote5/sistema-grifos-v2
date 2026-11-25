import { formatoHora } from '@grifo/compartido/ui';
import { useEffect, useState } from 'react';
import type { Jornada } from '../consultas/useJornada';

const dos = (n: number) => String(n).padStart(2, '0');

/** Segundos → «03:42:10». */
function reloj(segundos: number): string {
  return `${dos(Math.floor(segundos / 3600))}:${dos(Math.floor((segundos % 3600) / 60))}:${dos(segundos % 60)}`;
}

/** Minutos → «3 h 42 min» (el texto del ingreso tras cerrar el turno). */
export function formatoDeTrabajado(minutos: number): string {
  return `${Math.floor(minutos / 60)} h ${minutos % 60} min`;
}

/**
 * La jornada en la cabecera (prototipo Main): un contador HH:MM:SS que parte de `segundosTrabajados` y avanza con el
 * reloj monotónico (`performance.now()`): no se desfasa si alguien cambia la hora del equipo. Debajo, el turno
 * («turno hasta las 14:00» o, pasado el fin, «extra desde las 14:00») y la tardanza si la hay.
 */
export function BarraDeJornada({ jornada }: { jornada: Jornada }) {
  // Cada respuesta nueva reinicia el origen: segundos de la API + lo que corrió el reloj monotónico desde que llegó.
  const [referencia, setReferencia] = useState(() => ({ jornada, marca: performance.now() }));
  if (referencia.jornada !== jornada) setReferencia({ jornada, marca: performance.now() });
  const origen = referencia.marca;
  const [ahora, setAhora] = useState(origen);

  useEffect(() => {
    setAhora(performance.now());
    const temporizador = setInterval(() => setAhora(performance.now()), 1000);
    return () => clearInterval(temporizador);
  }, [origen]);

  const corridoMs = Math.max(0, ahora - origen);
  const trabajados = (jornada.segundosTrabajados ?? 0) + Math.floor(corridoMs / 1000);

  // La hora «de ahora» es la del servidor más lo corrido: tampoco depende del reloj del equipo.
  const horaDelServidor = jornada.ahora == null ? undefined : Date.parse(jornada.ahora) + corridoMs;
  const fin = jornada.programadoFin == null ? undefined : Date.parse(jornada.programadoFin);
  const pasadoElFin = horaDelServidor !== undefined && fin !== undefined && horaDelServidor >= fin;
  const turno =
    jornada.programadoFin == null
      ? 'sin turno programado'
      : pasadoElFin
        ? `extra desde las ${formatoHora(jornada.programadoFin)}`
        : `turno hasta las ${formatoHora(jornada.programadoFin)}`;
  const tardanza = jornada.minutosTardanza ?? 0;

  return (
    <div className="t-jornada">
      <span className="t-cabecera__suave">Jornada</span>
      {/* Sin aria-live: un contador que corre cada segundo no se anuncia. */}
      <time className="t-jornada__contador">{reloj(trabajados)}</time>
      <div className="t-jornada__detalle">
        <span className="t-cabecera__suave">{turno}</span>
        {tardanza > 0 && <span className="t-jornada__tardanza">Tardanza: {tardanza} min</span>}
      </div>
    </div>
  );
}
