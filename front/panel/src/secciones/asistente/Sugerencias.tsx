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

/** El tutorial del panel (backend 4.31): las guías son para el administrador. */
const GUIAS = { texto: 'Guías de uso', pregunta: '¿Qué guías tienes?' } as const;

/**
 * La guía de cada pantalla, por cómo empieza su ruta: en la burbuja, PetroIA la ofrece primero. Combustibles y
 * estaciones no tienen: cambiar un precio y bloquear una estación son del dueño (backend 4.31).
 */
const GUIA_DE_LA_PANTALLA: ReadonlyArray<readonly [string, string]> = [
  ['/cajas', '¿Cómo cierro una caja?'],
  ['/solicitudes', '¿Cómo apruebo el ingreso de un operador?'],
  ['/programacion', '¿Cómo programo los turnos?'],
  ['/personal', '¿Cómo registro a un trabajador?'],
  ['/terminales', '¿Cómo saco a un operador de una terminal?'],
  ['/reportes', '¿Cómo descargo un reporte?'],
];

type SugerenciasProps = {
  rol: Rol;
  /** La ruta que se está viendo: con ella el administrador recibe la guía de esa pantalla. */
  ruta?: string;
  deshabilitadas: boolean;
  alElegir: (pregunta: string) => void;
};

/** Preguntas de un toque; cada rol ve solo las que su rol puede consultar. */
export function Sugerencias({ rol, ruta, deshabilitadas, alElegir }: SugerenciasProps) {
  const deLaPantalla = GUIA_DE_LA_PANTALLA.find(([inicio]) => ruta === inicio || ruta?.startsWith(`${inicio}/`) === true)?.[1];
  const lista =
    rol === 'ADMIN'
      ? [...(deLaPantalla !== undefined ? [{ texto: 'Guía de esta pantalla', pregunta: deLaPantalla }] : []), ...COMUNES, ...DEL_ADMIN, GUIAS]
      : COMUNES;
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
