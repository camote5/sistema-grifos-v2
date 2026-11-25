import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '@fontsource-variable/inter';
import '@grifo/compartido/ui/estilos.css';
import './terminal.css';
import { App } from './App';
import { crearRaiz } from './raiz';
import { registrarServiceWorker } from './registrarServiceWorker';

const raiz = document.getElementById('raiz');
if (!raiz) {
  throw new Error('Falta el elemento #raiz en index.html');
}

// La raíz de la aplicación se crea aquí, una vez, fuera del render.
const aplicacion = crearRaiz();

createRoot(raiz).render(
  <StrictMode>
    <App raiz={aplicacion} />
  </StrictMode>,
);

// Solo en producción: guarda la aplicación para abrir al instante (ver public/sw.js).
registrarServiceWorker();
