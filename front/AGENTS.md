# AGENTS.md — front/

Resumen de [`docs/v2/frontend.md`](../docs/v2/frontend.md), que manda ante cualquier duda.

## Estructura

Monorepo pnpm (`pnpm-workspace.yaml`): `panel/` (`@grifo/panel`, Vite + React), `terminal/` (`@grifo/terminal`,
la terminal de playa) y `compartido/` (`@grifo/compartido`, TypeScript sin compilar, se importa por ruta:
`@grifo/compartido/api`). En `compartido/` ya existen `api/`, `sesion/`, `en-vivo/` y `ui/`.
Una pantalla o sección no importa nada de otra; lo que dos usan va a `compartido/`.
`compartido/api/esquema.d.ts` es generado: no se edita a mano, se regenera con `pnpm tipos`.

## Convenciones

- Dominio en español sin tildes; lo técnico del framework en inglés. Componentes `PascalCase`,
  hooks `use` + español, props de eventos `on` + verbo, pruebas junto al archivo.
- Props tipadas con `type <Componente>Props`, sin `any`, mínimas y con forma del dominio;
  composición antes que interruptores; los eventos entregan el dato, no el evento del DOM;
  `key` estable con el id del dominio; `memo`/`useMemo`/`useCallback` solo con medición.
- Estado: datos de la API con TanStack Query; filtros del panel en la URL; interfaz local con
  `useState`; sesión solo en memoria (nunca `localStorage`/`sessionStorage`).
- Dinero y cantidades: llegan como número JSON (BigDecimal de Jackson); el front solo los convierte a texto
  para mostrarlos con `Intl.NumberFormat('es-PE')` (sin aritmética, exacto hasta 15 cifras); si algún día
  calcula montos, se pide texto a la API.
- El panel solo se sirve por HTTPS o localhost (contexto seguro): la renovación entre pestañas usa Web
  Locks; el gateway lo garantiza escuchando solo en 127.0.0.1 detrás de Funnel.
- Toda petición lleva `X-Grifo-Cliente: navegador`. Sin `dangerouslySetInnerHTML`.
- Accesibilidad: elementos nativos, contraste 4.5:1, `aria-live` y `role="alert"`, foco visible.
- Pruebas: Vitest + Testing Library (por rol y etiqueta) + MSW con `onUnhandledFrame: 'error'`.

## Modern Web Guidance

Antes de escribir HTML, CSS o JavaScript de interfaz se consulta `/modern-web-guidance <tema>`.
El panel es Baseline "ampliamente disponible"; la terminal puede usar lo "recién disponible".

## Comandos (desde `front/`)

```bash
pnpm install
pnpm typecheck                     # tsc --noEmit en cada paquete
pnpm test                          # vitest run en cada paquete
pnpm --filter @grifo/panel dev     # panel en http://localhost:5173 (reenvía /api a :8081)
pnpm --filter @grifo/panel build
pnpm --filter @grifo/terminal dev  # terminal en http://localhost:5174 (reenvía /api a :8081 con canal terminal)
pnpm --filter @grifo/terminal e2e  # Playwright (Chromium real, en local); necesita una API propia en 8092, ver terminal/e2e/README.md
pnpm tamano                        # presupuesto de JavaScript del panel (250 KB) y la terminal (150 KB)
pnpm tipos                         # regenera los tipos; la API local debe correr con GRIFO_OPENAPI_PUBLICO=true
```

Al cerrar cada tarea: `pnpm -r typecheck && pnpm -r test` en verde.
