import { Boton } from '@grifo/compartido/ui';

type Rol = 'ADMIN' | 'DUENO' | string | undefined;

const COMUNES = [
  { texto: 'Ventas de ayer', pregunta: '¿Cuánto se vendió ayer?' },
  { texto: 'Stock de tanques', pregunta: '¿Cuánto stock queda en los tanques?' },
  { texto: 'Merma del mes', pregunta: '¿Cómo va la merma de este mes?' },
] as const;

/** Solo el administrador consulta al personal: la IA filtra las consultas por rol y el dueño nunca las recibe. */
const DEL_ADMIN = [
  { texto: 'Turnos de mañana', pregunta: '¿Quién trabaja mañana?' },
  { texto: 'Tardanzas de hoy', pregunta: '¿Quién llegó tarde hoy?' },
  { texto: 'Anomalías de la semana', pregunta: '¿Qué anomalías hubo esta semana?' },
] as const;

type SugerenciasProps = {
  rol: Rol;
  deshabilitadas: boolean;
  alElegir: (pregunta: string) => void;
};

/** Preguntas de un toque; cada rol ve solo las que su rol puede consultar. */
export function Sugerencias({ rol, deshabilitadas, alElegir }: SugerenciasProps) {
  const lista = rol === 'ADMIN' ? [...COMUNES, ...DEL_ADMIN] : COMUNES;
  return (
    <div role="group" aria-label="Sugerencias" className="asistente-sugerencias">
      {lista.map((s) => (
        <Boton key={s.texto} disabled={deshabilitadas} onClick={() => alElegir(s.pregunta)}>
          {s.texto}
        </Boton>
      ))}
    </div>
  );
}
