# Panel en React, parte 2f — Clientes y crédito — Implementation Plan

**Fecha:** 23/11/26

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Objetivo:** clientes y líneas de crédito en el panel React, equivalentes a `v2-panel-django:web/configuracion/`
(`clientes`, `cliente`, `credito*`) y las plantillas `configuracion/clientes.html` y `linea_credito.html`.

**Arquitectura:** sección `front/panel/src/secciones/clientes/` (lista, formulario, línea de crédito con sus
partes), grupo «Personas» de `GRUPOS_DEL_MENU`. Sin cambios en `api/`.

**Stack y Spec:** los de la parte 2b (sus Restricciones globales rigen aquí), la hoja de ruta
`2026-11-23-panel-react-partes-2c-2f.md` y `docs/v2/backend.md` 4.15 (líneas de crédito).

## Global Constraints (Restricciones globales)

- Todas las de la parte 2b. Rama `front/v2-panel-react-2f` desde `develop` con la 2e fusionada.
- Roles: lista y línea las ven ADMIN y DUEÑO; crear/editar clientes, cambiar la línea, unidades, pagos,
  anulaciones, adjuntos y devoluciones: solo ADMIN; descargas (documentos y zip): ADMIN y DUEÑO.
- Montos (límite, pagos, topes) se escriben y envían como texto (hasta 2 decimales); nunca se calculan
  saldos en el front: deuda y disponible vienen de la API.
- Adjuntos: PDF, JPG o PNG de hasta 5 MB (lo valida también el front antes de subir); `multipart/form-data`
  por el cliente con sesión.

## Review Focus (Foco de revisión)

1. Pago mayor que la deuda, o con monto `0`/vacío → mensaje de la API o del front; nada se descuenta en el
   front. Tarea 3.
2. Adjunto de 6 MB o `.docx` → mensaje antes de subir. Tarea 3.
3. Cambiar el límite sin motivo → mensaje («Motivo (obligatorio)»). Tarea 2.
4. Anular un pago ya anulado o de un período cerrado → el mensaje de la API; la tabla se vuelve a pedir.
   Tarea 3.
5. Lista de clientes grande → por partes con `q`, `limite` y `antesDe`; buscar no repite filas. Tarea 1.

---

### Task 1 (Tarea 1): Clientes

**Files:** Create `secciones/clientes/{Clientes.tsx,FormularioCliente.tsx}`, `consultas/useClientes.ts`;
Modify `claves.ts` (`claves.clientes.*`), `rutas.tsx` (`/clientes?q=`, `/clientes/nuevo|:id`), `MenuPrincipal.tsx`
(«Clientes»); Test `Clientes.test.tsx`.

**Interfaces:** Consumes `GET /api/v1/clientes?q=&limite=50&antesDe=` (cursor `X-Siguiente`), `GET/POST/PUT
/clientes[/{id}]`, `GET /clientes/{id}/linea` (deuda, disponible, estado para la lista). Referencia:
`configuracion/clientes.html`, `views.clientes|cliente`, `web/configuracion/forms.py`.

- [ ] «Clientes con crédito»: búsqueda con «Buscar», tabla Cliente, RUC, Límite, Deuda, Disponible, Estado
  (Pastilla), «Línea», «Editar»; «Cargar 50 anteriores»; «Nuevo cliente» (ADMIN).
- [ ] Formulario con los campos y validaciones de Django (RUC de 11 dígitos, etc.).
- [ ] Prueba que falla: buscar pone `?q=` y pide desde la primera página; paginar no repite; DUENO no ve
  «Nuevo cliente» ni «Editar».
- [ ] Commit `V2: clientes en el panel`.

### Task 2 (Tarea 2): Línea de crédito: estado, límite y estado de cuenta

**Files:** Create `secciones/clientes/{LineaDeCredito.tsx,CambioDeLinea.tsx,EstadoDeCuenta.tsx,HistorialDeLinea.tsx}`,
`consultas/useLinea.ts`; Modify `rutas.tsx` (`/clientes/:id/credito?mes=`); Test `LineaDeCredito.test.tsx`.

**Interfaces:** Consumes `GET/POST /api/v1/clientes/{id}/linea` (`{estado, limite, motivo}` — leer el DTO),
`GET /clientes/{id}/periodos`, `GET /clientes/{id}/cuenta?mes=`. Referencia: `linea_credito.html`,
`views.credito|credito_linea`.

- [ ] Cabecera: estado, límite, deuda, disponible; «Cambio de línea» (Estado, «Nuevo límite (S/)», «Motivo
  (obligatorio)», «Guardar cambio», ADMIN).
- [ ] «Estado de cuenta» del mes (selector de período): Fecha, Comprobante, Placa, Km, Combustible, «A
  crédito», SUNAT; «Historial de la línea» (Fecha, Cambio, Motivo, Por).
- [ ] Prueba que falla: sin motivo → mensaje; el límite va como texto; cambiar de mes pone `?mes=` y
  vuelve a pedir; DUENO ve todo sin el formulario.
- [ ] Commit `V2: linea de credito en el panel`.

### Task 3 (Tarea 3): Pagos, documentos, devoluciones y descargas

**Files:** Create `secciones/clientes/{Pagos.tsx,RegistrarPago.tsx,Documentos.tsx,Devoluciones.tsx,DescargaZip.tsx}`;
Modify `compartido/api` (si hace falta, envío `multipart` con sesión); Test `Pagos.test.tsx`, `Documentos.test.tsx`.

**Interfaces:** Consumes `POST /clientes/{id}/pagos` (multipart: monto, medio, referencia, observación,
documentos opcionales — leer el controlador), `POST /pagos/{pid}/anular`, `POST /clientes/{id}/{de}/{rid}/documentos`,
`GET /clientes/{id}/documentos/{did}`, `POST /devoluciones/{did}/registrar`, `GET
/clientes/{id}/comprobantes/descarga?desde=&hasta=` (zip). Referencia: `linea_credito.html`,
`views.credito_pago|credito_anular_pago|credito_adjunto|credito_devolucion|credito_documento|credito_descarga`.

- [ ] «Pagos del mes» (Fecha, Monto, Medio, Referencia, Documentos con «Adjuntar»/«Subir», «Anular pago»
  con confirmación) y «Registrar pago» («Monto (S/)», medio, referencia, «Observación», «Documentos
  firmados (opcional)»).
- [ ] «Devoluciones» (comprobante anulado, monto, «Registrar devolución»).
- [ ] «Descargar comprobantes»: rango y «Descargar zip» (fetch autenticado → Blob).
- [ ] Prueba que falla: adjunto de 6 MB o `.docx` → mensaje sin subir; el pago va como multipart con
  `monto` texto; anular pide confirmación y vuelve a pedir; el zip se descarga con el nombre de la API.
- [ ] Commit `V2: pagos documentos y devoluciones de credito`.

### Task 4 (Tarea 4): Unidades autorizadas

**Files:** Create `secciones/clientes/Unidades.tsx`; Test `Unidades.test.tsx`.

**Interfaces:** Consumes `GET/POST /clientes/{id}/unidades`, `PUT /clientes/{id}/unidades/{uid}` (placa,
descripción, topes por carga y por día opcionales, combustibles permitidos — ninguno = todos, activa).
Referencia: la parte «Unidades autorizadas» de `linea_credito.html`, `views.credito_unidad`.

- [ ] Tabla (Placa, Descripción, «Tope por carga», «Tope por día», Combustibles, estado) con «Dar de baja /
  Reactivar»; «Agregar unidad» con los campos de Django.
- [ ] Prueba que falla: placa duplicada → el 409; topes como texto; sin combustibles marcados se envía la
  lista vacía (= todos).
- [ ] `docs/v2/frontend.md` «Estado»: panel completo (2a–2f). Commit `V2: unidades autorizadas de credito`.

## Cobertura

| Django `web/configuracion` | Tarea |
|---|---|
| `clientes`, `cliente` | 1 |
| `credito`, `credito_linea` | 2 |
| `credito_pago`, `credito_anular_pago`, `credito_adjunto`, `credito_devolucion`, `credito_documento`, `credito_descarga` | 3 |
| `credito_unidad` | 4 |
