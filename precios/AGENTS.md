# AGENTS.md — precios/ (ms-precios)

Reglas comunes en [`../AGENTS.md`](../AGENTS.md); estándar en [`../docs/estandar-codigo.md`](../docs/estandar-codigo.md).
Servicio de precios de combustible: Spring Boot 4.2 · Java 25 · Maven · paquete `pe.edu.tecsup.grifo.precios`.

## Reglas

- **Es el único escritor de precios.** La API solo copia lo que él publica (`GET /precios/vigentes?desdeVersion`);
  nadie más escribe `precio_publicado`.
- **Escribe solo en su base `grifo_precios`**, con sus migraciones en `src/main/resources/db/migration/`. Nunca toca
  la base de la API ni sus migraciones (`datos/migraciones/`). Una migración aplicada no se edita: se agrega otra.
- **Nunca en la ruta de una venta.** La API no lo llama al vender ni cotizar; una falla suya (o de una fuente) solo
  retrasa precios, nunca frena una venta. El notificador y los recolectores no lanzan: registran y reintentan.
- **Ante la duda, se retiene.** Un valor mal leído o un salto absurdo no se publica (`RETENIDO` con su motivo);
  una lista que no se lee queda `ILEGIBLE`.
- **Idempotente y seguro con dos réplicas:** la misma lista o el mismo cálculo no duplican versiones (UNIQUE en SQL,
  bloqueo de las sedes y de la versión al publicar).
- **Pruebas sin internet:** archivos guardados (`src/test/resources/fuentes/`) y `MockRestServiceServer`; base
  temporal vacía `grifo_precios_pruebas`, nunca una de desarrollo.
- Dinero con `BigDecimal`/`numeric`; sin credenciales en el código (variables de entorno y `.env.example`);
  mensajes en español; errores HTTP en RFC 9457 (`ErroresHttp`); la clave de servicio se compara con
  `MessageDigest.isEqual`.
- Todo endpoint nuevo va bajo una regla de `comun/SeguridadConfig` y una prueba en `SeguridadTest`; la escritura es
  solo del `DUENO`.

## Probar

```bash
docker exec grifo2_db createdb -U grifo grifo_precios_pruebas
cd precios && ./mvnw -B verify
```
