# El despacho completo viaja al centro — plan de implementación

**Fecha:** 27/11/26

**Objetivo:** que el centro tenga, de cada despacho de cada sede, el tanque, los galones y la hora, con la misma forma
que la vista `analitica.despacho_de_tanque` de una sede.

**Arquitectura:** la venta ya viaja con sus despachos, leídos de la vista `analitica.despacho`. La vista suma tres
columnas (sede) y la tabla del centro también; el centro arma sus sentencias con las columnas reales de la tabla, así
que no cambia código Java. El contrato de eventos solo crece.

**Stack:** PostgreSQL (Flyway), Spring Boot (pruebas con JUnit y una base temporal vacía).

**Spec:** `docs/superpowers/specs/2026-11-27-asistente-conversacional-y-quiebre-en-el-centro-design.md`, sección 2.

## Global Constraints (Restricciones globales)

- No sale de la sede nada más del despacho: ni quién despachó ni el precio.
- Una sede sin actualizar sigue entrando al centro.
- Las pruebas corren contra una base temporal vacía. Los datos de E03 no se tocan.

## Review Focus (Foco de revisión)

- Despacho con la forma anterior (`id`, `manguera_id`): entra con nulos y no aparece en `despacho_de_tanque`.
- Reenvío de una venta ya guardada: rellena el despacho, no lo duplica.
- Dos sedes con el mismo id de tanque: no se suman entre sí.
- La hora llega con zona y se guarda como instante.
- Permisos del rol de la analítica del centro sobre la vista nueva.

---

### Task 1 (Tarea 1): la sede envía el despacho completo

**Files:** crear `datos/migraciones/V34__despacho_completo_para_el_centro.sql`; probar en
`api/src/test/java/pe/edu/tecsup/grifo/central/BandejaDeSalidaTest.java`.

- [ ] **Step 1 (Paso 1):** prueba `los_despachos_de_la_venta_viajan_con_su_tanque_sus_galones_y_su_hora`: el despacho
  de la venta leída trae `tanque_id` = tanque del escenario, `galones` = 10.000, `fecha_hora`, y solo esas cinco llaves.
- [ ] **Step 2 (Paso 2):** verla fallar (`-Dtest=BandejaDeSalidaTest`).
- [ ] **Step 3 (Paso 3):** `CREATE OR REPLACE VIEW analitica.despacho` con las tres columnas al final.
- [ ] **Step 4 (Paso 4):** verla pasar.

### Task 2 (Tarea 2): el centro guarda y muestra el despacho completo

**Files:** crear `central/src/main/resources/db/migration/V4__despacho_completo.sql`; probar en
`EventosDeCeldaTest` y `AnaliticaDelCentroTest`.

- [ ] **Step 1 (Paso 1):** pruebas: el despacho viejo entra con nulos y el completo lo rellena; la vista
  `analitica.despacho_de_tanque` une con `analitica.tanque` por id global y separa las sedes; sin tanque no aparece.
- [ ] **Step 2 (Paso 2):** verlas fallar.
- [ ] **Step 3 (Paso 3):** columnas `tanque_id BIGINT`, `galones NUMERIC(12,3)`, `fecha_hora TIMESTAMPTZ`; la vista;
  índice por `fecha_hora`; permisos del rol `grifo_analitica_centro`.
- [ ] **Step 4 (Paso 4):** verlas pasar; correr las dos baterías completas.

### Task 3 (Tarea 3): documentación

`docs/v2/backend.md` 4.16 y 4.21, `datos/diccionario-de-datos.md`, `datos/modelo-er-v2.md`.

### Task 4 (Tarea 4): reenvío en la demo (después del despliegue, con permiso del usuario)

1. Confirmar las dos instancias de ms-central reiniciadas con V4 y E01/E02 en V34.
2. En E01 y E02: `INSERT INTO evento_salida (tabla, fila_id) SELECT 'venta', id FROM venta ORDER BY id`.
3. Esperar a que la bandeja quede en cero (hasta 20 lotes de 300 por pasada, cada 5 s).
4. Comparar `sum(galones)` por tanque entre la sede y `analitica.despacho_de_tanque` del centro,
   y que `SELECT sede_id, count(*) FROM consolidado.despacho WHERE tanque_id IS NULL GROUP BY 1` dé cero en E01 y E02.
   E03 no se reenvía (sus datos no se tocan): su historia por tanque en el centro empieza el día del despliegue.
