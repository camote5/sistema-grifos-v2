# Quiebre de stock de toda la empresa — plan de implementación

**Fecha:** 27/11/26

**Objetivo:** que el asistente del centro diga cuándo llega a su mínimo cada tanque de toda la empresa, agrupado por
sede, o de la sede nombrada, con los datos de la copia del centro.

**Arquitectura:** la analítica del centro ya corre el mismo `pronostico/` sobre `analitica.despacho_de_tanque` (entrega
2). Se le suma una ruta, solo en el centro, con el stock y el mínimo de cada tanque según la copia. El asistente del
centro junta esa ruta, el consumo esperado y las sedes de ms-central, y calcula la fecha con el mismo código de una sede.

**Stack:** Django (analítica), FastAPI (asistente), unittest.

**Spec:** `docs/superpowers/specs/2026-11-27-asistente-conversacional-y-quiebre-en-el-centro-design.md`, sección 3.

## Global Constraints (Restricciones globales)

- La respuesta es siempre de plantilla; toda cifra sale de los hechos.
- Sin sede: todos los tanques, agrupados por sede y ordenados por urgencia. Con sede: solo esa.
- Si los datos de una sede tienen más de una hora, la respuesta lo dice.
- En una sede (sin `IA_SEDES`) la consulta no cambia.

## Review Focus (Foco de revisión)

- Dos sedes con el mismo código de tanque: no se mezclan.
- Sede callada, sin latido registrado o con una hora ilegible: no se da por reciente.
- Tanque cuyo stock no llegó al centro: no se pronostica ni se trata como cero.
- Analítica o ms-central caídos: «no disponible»; un 401/403 se propaga.
- Sedes dadas de baja o fuera de `IA_SEDES`: no aparecen.

---

### Task 1 (Tarea 1): la analítica del centro da el stock de la copia

**Files:** `analitica/pronostico/{consumo,views,urls,tests}.py`.

**Interfaces — Produces:** `GET /analitica/v1/pronostico/tanques?estacionId=` →
`[{tanqueId, estacionId, estacion, estacionNombre, tanque, combustible, unidad, stockGal, nivelMinimoGal, stockEn}]`;
404 en una sede.

- [ ] Pruebas `StockDeLaCopiaTests` (stock, mínimo y hora; tanque sin stock; otra sede; 404 en una sede); verlas fallar.
- [ ] `consumo.stock_de_la_copia(estacion_id)` y `views.de_tanques`; verlas pasar con toda la batería.

### Task 2 (Tarea 2): el asistente del centro responde de toda la empresa

**Files:** `ia/asistente/{herramientas,app}.py`, `ia/pruebas/test_quiebre_de_la_empresa.py`.

**Interfaces — Consumes:** la ruta de la Tarea 1, `GET /analitica/v1/pronostico/consumo?dias=30&estacionId=` y
`GET /api/v1/sedes` de ms-central (`id`, `codigo`, `nombre`, `activa`, `ultimoLatido`).
**Produces:** `herramientas.quiebre_de_la_empresa(cliente, per, sede: str | None, de: dict[str, str], ahora=None)`.

- [ ] Pruebas de `EmpresaTests` y `ServicioDelCentroTests`; verlas fallar.
- [ ] Extraer `_fila_de_quiebre`, `_urgencia` y `_linea_de_quiebre` de `quiebre_de_stock` (sin cambiar su resultado).
- [ ] `quiebre_de_la_empresa`; en `app.py`, el centro no pide elegir sede para esta consulta y la usa con o sin sede.
- [ ] Verlas pasar con toda la batería del asistente.

### Task 3 (Tarea 3): configuración y documentación

`IA_ANALITICA_URL` en `despliegue/centro/compose.borde.yml`; `docs/v2/backend.md` 4.12, 4.16 y 4.22; `ia/README.md`;
`ia/.env.example`.

## Rulings (Decisiones tomadas al construir)

- «Datos de más de una hora» se mide por el último latido de la sede y no por `stock_en`: el stock solo se reenvía
  cuando cambia, y una sede al día sin ventas tendría un `stock_en` viejo. Si se equivoca: una sede en línea cuya
  bandeja de salida está atrasada no llevaría aviso.
- Nombrando una sede, el token se sigue comprobando contra esa sede (como en las demás consultas). Si se equivoca: con
  la sede caída no se puede preguntar por ella aunque la copia esté en el centro; sin nombrarla sí aparece.
