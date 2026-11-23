import { readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, relative, resolve, sep } from 'node:path';
import { describe, expect, it } from 'vitest';

const RAIZ = resolve(__dirname);

function archivos(carpeta: string): string[] {
  return readdirSync(carpeta).flatMap((nombre) => {
    const ruta = join(carpeta, nombre);
    return statSync(ruta).isDirectory() ? archivos(ruta) : /\.(tsx?|css)$/.test(nombre) ? [ruta] : [];
  });
}

/** Cada import relativo de `from '...'`, `import '...'` y `@import '...'`. */
function importsRelativos(texto: string): string[] {
  return [...texto.matchAll(/(?:from|import)\s*(?:\()?\s*['"](\.{1,2}\/[^'"]*)['"]/g)].map((m) => m[1]!);
}

describe('las secciones del panel', () => {
  it('ninguna importa de otra sección (frontend.md §1): lo compartido vive en componentes/ o consultas/', () => {
    const secciones = readdirSync(RAIZ).filter((n) => statSync(join(RAIZ, n)).isDirectory());
    expect(secciones.length).toBeGreaterThan(5);
    const infracciones: string[] = [];
    for (const seccion of secciones) {
      for (const archivo of archivos(join(RAIZ, seccion))) {
        for (const importado of importsRelativos(readFileSync(archivo, 'utf8'))) {
          const destino = resolve(dirname(archivo), importado);
          const [primera] = relative(RAIZ, destino).split(sep);
          if (!destino.startsWith(RAIZ + sep)) continue;
          if (primera !== seccion) infracciones.push(`${relative(RAIZ, archivo)} -> ${importado}`);
        }
      }
    }
    expect(infracciones).toEqual([]);
  });

  it('ninguna usa como clase la raíz de otra sección (los estilos de una no se cargan en la otra)', () => {
    const secciones = readdirSync(RAIZ).filter((n) => statSync(join(RAIZ, n)).isDirectory());
    const infracciones: string[] = [];
    for (const seccion of secciones) {
      for (const archivo of archivos(join(RAIZ, seccion)).filter((a) => a.endsWith('.tsx') && !a.endsWith('.test.tsx'))) {
        const texto = readFileSync(archivo, 'utf8');
        for (const [, clases] of texto.matchAll(/className=["']([^"']*)["']/g)) {
          for (const clase of clases!.split(/\s+/)) {
            const otra = secciones.find((o) => o !== seccion && clase === o);
            if (otra) infracciones.push(`${relative(RAIZ, archivo)} usa la clase «${clase}»`);
          }
        }
      }
    }
    expect(infracciones).toEqual([]);
  });
});
