# AGENTS.md — analitica/

- **Solo lectura.** Nada aquí escribe en la base: ni `INSERT`, ni `UPDATE`, ni modelos con migraciones.
  Si un cambio necesita escribir, va en `api/` (Spring).
- **Solo el esquema `analitica`.** Las consultas leen `analitica.*`. Si falta una columna, se agrega a
  la vista en una migración nueva de `datos/migraciones/`, nunca leyendo `public`. Ninguna vista lleva
  hashes, credenciales, secretos, XML, documentos de clientes ni DNI.
- **Sin cálculos del negocio.** Sumar y agrupar sí; reglas (stock teórico, merma, crédito) no: esas
  son de Spring.
- **Pronosticar sí** (`pronostico/`): es estadística sobre sumas diarias, no una regla. Todo pronóstico
  se mide contra un promedio simple sobre días que no vio y responde con el método usado y su error. No
  dice cuándo se acaba un tanque: eso necesita el stock, que es de Spring, y lo junta el asistente.
  Internamente usa coma flotante (son estimaciones); lo que responde es `Decimal` a 3 decimales.
- **Hallazgos sí** (`hallazgos/`): patrones en los cierres de caja (contar, sumar y comparar dos períodos), con
  umbrales por variable de entorno. Solo describen: no deciden si se avisa ni proponen nada (eso es del asistente).
  Nombran personas: solo `ADMIN` y `DUENO`. Faltas, merma y stock siguen siendo reglas de Spring.
- **Decimales exactos:** `numeric` en SQL y `Decimal` en Python. La respuesta los conserva
  (`nucleo/renderizador.py`); nunca `float`.
- **Sin secretos en el código** ni valores por defecto para ellos: todo por variables de entorno.
- Pruebas: `.venv/bin/python manage.py test --settings=analitica.settings_pruebas` (base temporal).
