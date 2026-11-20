# AGENTS.md — analitica/

- **Solo lectura.** Nada aquí escribe en la base: ni `INSERT`, ni `UPDATE`, ni modelos con migraciones.
  Si un cambio necesita escribir, va en `api/` (Spring).
- **Solo el esquema `analitica`.** Las consultas leen `analitica.*`. Si falta una columna, se agrega a
  la vista en una migración nueva de `datos/migraciones/`, nunca leyendo `public`. Ninguna vista lleva
  hashes, credenciales, secretos, XML, documentos de clientes ni DNI.
- **Sin cálculos del negocio.** Sumar y agrupar sí; reglas (stock teórico, merma, crédito) no: esas
  son de Spring.
- **Decimales exactos:** `numeric` en SQL y `Decimal` en Python. La respuesta los conserva
  (`nucleo/renderizador.py`); nunca `float`.
- **Sin secretos en el código** ni valores por defecto para ellos: todo por variables de entorno.
- Pruebas: `.venv/bin/python manage.py test --settings=analitica.settings_pruebas` (base temporal).
