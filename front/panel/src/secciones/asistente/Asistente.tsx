import { CabeceraDePagina } from '../../componentes/CabeceraDePagina';
import { ChatAbierto } from './ChatAbierto';

/**
 * La vista grande del chat con PetroIA. La conversación vive en `ChatProvider` (en el `Marco`): al volver a esta
 * página sigue ahí, y una pregunta en curso no se corta al salir. El chat es el mismo que despliega la burbuja
 * (`ChatAbierto`). Nada va al almacenamiento del navegador.
 */
export function Asistente() {
  return (
    <div className="asistente">
      <CabeceraDePagina
        titulo="PetroIA"
        subtitulo="Pregunta o revisa sus avisos. Solo consulta: no cambia nada."
      />
      <section aria-label="Chat con el asistente" className="g-tarjeta asistente-chat">
        <ChatAbierto titulo={<strong>PetroIA</strong>} />
      </section>
    </div>
  );
}
