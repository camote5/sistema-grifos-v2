# Panel en React, parte 2c — Islas, Tanques y Combustibles — Implementation Plan

**Fecha:** 23/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** la estructura física y los combustibles del grifo en el panel React, equivalentes a
`v2-panel-django:web/inventario/` (vistas y plantillas `inventario/*`).

**Arquitectura:** secciones en `front/panel/src/secciones/{islas,tanques,combustibles}/` cargadas por
partes, hooks en `consultas/`, piezas del aspecto ya alineado (`CabeceraDePagina`, `g-tarjeta`, `Pastilla`,
`Tabla`, `Dialogo`, `Campo`). Grupo «Operación» de `GRUPOS_DEL_MENU`. Sin cambios en `api/`.

**Stack y Spec:** los de la parte 2b (`docs/superpowers/plans/2026-11-23-panel-react-parte-2b.md`, cuyas
Restricciones globales rigen aquí), la hoja de ruta `2026-11-23-panel-react-partes-2c-2f.md` y
`docs/v2/backend.md` (islas, surtidores, mangueras, ramales, tanques, productos y corrección 4.11).

## Global Constraints (Restricciones globales)

- Todas las de la parte 2b (aspecto del prototipo, contraste, dinero como texto, MWG, CSP, MSW, comandos).
- Rama `front/v2-panel-react-2c` desde `develop` con la 2b fusionada.
- Escribir es solo ADMIN (salvo «Cambiar precio»: ADMIN y DUEÑO); el DUEÑO ve las listas sin botones de
  escritura. Leer: personas del grifo (`SeguridadConfig.CONFIGURACION`).
- Corregir o eliminar islas, surtidores, mangueras, tanques y productos solo vale dentro del plazo de la
  API (`grifo.correccion.plazo`, 1 h) y sin movimientos: el panel muestra el botón y, si la API responde 409/422,
  su `detalle` en `role="alert"`; no adivina el plazo.
- Eliminar siempre pide confirmación con `Dialogo` («Eliminar <código>» y el texto de consecuencias de Django).

## Review Focus (Foco de revisión)

1. Precio escrito como `16,9`, `16.905`, `0` o vacío → mensaje claro y se envía texto (`"16.90"`). Tarea 3.
2. Crítico ≥ mínimo o mínimo ≥ capacidad en un tanque → mensaje antes de enviar (la regla de Django) y,
   si igual llega, el de la API. Tarea 2.
3. Eliminar algo con movimientos o fuera de plazo → el mensaje de la API, nada desaparece de la lista. Tareas 1–3.
4. Dos administradores cambian lo mismo a la vez → la lista se vuelve a pedir tras cada acción; un 409 se
   muestra tal cual. Tareas 1–3.
5. DUEÑO: ve islas, tanques y combustibles sin botones de escritura, pero sí «Cambiar precio». Tareas 1–3.

---

### Task 1 (Tarea 1): Islas, surtidores y mangueras

**Files:** Create `secciones/islas/{Islas.tsx,TarjetaDeIsla.tsx,Surtidor.tsx,FormularioManguera.tsx}`,
`consultas/useIslas.ts`; Modify `compartido/api/claves.ts` (`claves.islas.*`, `claves.ramales.*`), `rutas.tsx`
(`/islas`), `MenuPrincipal.tsx` («Islas»); Test `secciones/islas/Islas.test.tsx`.

**Interfaces:** Consumes `GET/POST /api/v1/islas`, `PUT/DELETE /islas/{id}`, `POST/PUT/DELETE
/islas/{id}/surtidores[/{sid}]`, `POST/PUT/DELETE /islas/{id}/surtidores/{sid}/mangueras[/{mid}]`, `GET /ramales`.
Contenido y textos: `git show v2-panel-django:web/plantillas/inventario/islas.html` y `web/inventario/views.py`.

- [ ] Encabezado «Islas y surtidores» con el texto de ayuda de Django; botón «Agregar isla <n>» (numeración
  siguiente que calcula la API o Django; leer cómo lo obtenía la vista).
- [ ] Una tarjeta por isla: código, nombre, estado (Pastilla), «Activar/Desactivar», corrección de código y
  nombre («Guardar corrección»), «Eliminar»; dentro, sus surtidores (S1-I1…) con estado y acciones, y la
  tabla de mangueras (Manguera, Ramal, Producto, Tanque, Estado) con «Reasignar» ramal (solo ramales libres)
  y «Agregar manguera» hasta 6 por surtidor; «Agregar surtidor S<n>».
- [ ] Prueba que falla (MSW): ADMIN agrega isla y la lista se vuelve a pedir; desactivar un surtidor envía
  `PUT` con `activo:false`; eliminar abre el diálogo y un 409 «tiene movimientos» se muestra; un surtidor
  con 6 mangueras no ofrece «Agregar manguera»; DUENO no ve botones.
- [ ] Commit `V2: islas surtidores y mangueras en el panel`.

### Task 2 (Tarea 2): Tanques y ramales

**Files:** Create `secciones/tanques/{Tanques.tsx,FormularioTanque.tsx}`, `consultas/useTanques.ts`; Modify
`claves.ts` (`claves.tanques.*`), `rutas.tsx` (`/tanques`, `/tanques/nuevo`, `/tanques/:id`), `MenuPrincipal.tsx`
(«Tanques»), `secciones/resumen/NivelesDeTanques.tsx` (enlace «Ver tanques» del prototipo); Test
`secciones/tanques/Tanques.test.tsx`.

**Interfaces:** Consumes `GET/POST /api/v1/tanques`, `GET/PUT/DELETE /tanques/{id}`, `DELETE
/tanques/{id}/ramales/{rid}`, `GET /productos?tipo=COMBUSTIBLE`. Produces `validarNiveles(capacidad, minimo,
critico): string | null` (texto decimal; crítico < mínimo < capacidad, sin `parseFloat`: comparar como
decimales exactos).

- [ ] Lista (Código, Combustible, Capacidad, Mínimo, Crítico, Estado) con la unidad del combustible.
- [ ] Formulario nuevo/editar con el texto de Django («El nivel crítico debe ser menor que el mínimo, y el
  mínimo menor que la capacidad.»); en edición, la tabla de ramales (Ramal, Alimenta, Estado) con «Retirar»
  solo si está libre.
- [ ] Prueba que falla: `validarNiveles('10000','2000','2500')` → mensaje; `'10000','2000','500'` → `null`;
  `'1e4'` → mensaje; crear envía los valores como texto; retirar un ramal ocupado no muestra el botón.
- [ ] Commit `V2: tanques y ramales en el panel`.

### Task 3 (Tarea 3): Combustibles y precios

**Files:** Create `secciones/combustibles/{Combustibles.tsx,DetalleProducto.tsx,NuevoProducto.tsx,CambiarPrecio.tsx}`,
`consultas/useProductos.ts`; Modify `claves.ts`, `rutas.tsx` (`/combustibles`, `/combustibles/nuevo`,
`/combustibles/:id`), `MenuPrincipal.tsx` («Combustibles»), `secciones/resumen/Resumen.tsx` (acceso a «Cambiar
precio», que Django tenía en el Resumen); Test `secciones/combustibles/Combustibles.test.tsx`.

**Interfaces:** Consumes `GET/POST /api/v1/productos?tipo=`, `GET/PUT/DELETE /productos/{id}`,
`PUT /productos/{id}/precio` `{ precio: string }`, `GET /productos/{id}/precios`. Produces
`validarPrecio(texto): string | null` (`^\d{1,6}(\.\d{1,2})?$`, acepta coma; > 0).

- [ ] Lista «Combustibles y precios» con filtro Tipo (Todos, Combustible, Tienda) aplicado con «Filtrar»
  (Código, Nombre, Unidad, Precio vigente, Estado).
- [ ] Nuevo producto con el aviso de Django (código, tipo y unidad no se cambian después).
- [ ] Detalle: precio vigente, «Cambiar precio» (ADMIN y DUEÑO) en `Dialogo`, datos editables (ADMIN; tipo
  y unidad no editables) e «Historial de precios» (Precio, Desde, Hasta).
- [ ] Al cambiar un precio: mensaje «<nombre>: nuevo precio S/ x por <unidad>.» (de la respuesta) e
  invalidar `claves.monitoreo.estaciones()` y la lista; el aviso SSE `precio` también invalida la lista.
- [ ] Prueba que falla: `validarPrecio` con `''`, `'0'`, `'16,9'`(→`'16.90'`), `'16.905'`; el `PUT` lleva
  `"16.90"`; DUENO cambia precio pero no ve «Editar» ni «Eliminar»; el historial lista 3 precios.
- [ ] `docs/v2/frontend.md` «Estado»: parte 2c hecha. Commit `V2: combustibles y precios en el panel`.

## Cobertura

| Django `web/inventario` | Tarea |
|---|---|
| `lista_islas`, `crear_isla`, `cambiar_estado_isla`, `corregir_isla`, `eliminar_isla`, surtidores y mangueras | 1 |
| `lista_tanques`, `nuevo_tanque`, `editar_tanque`, `eliminar_tanque`, `retirar_ramal` | 2 |
| `lista_productos`, `nuevo_producto`, `detalle_producto`, `editar_producto`, `cambiar_precio`, `eliminar_producto`; `tablero:cambiar_precio` | 3 |
