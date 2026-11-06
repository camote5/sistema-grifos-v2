-- Emisor propio a SUNAT (SEE-Del Contribuyente; docs/v2/backend.md 4.4).
-- Cada comprobante guarda el XML firmado al vender, tal cual se envía, y el CDR que devuelve SUNAT:
-- es obligación legal conservarlos. Van aparte para no engordar la tabla comprobante.
CREATE TABLE comprobante_archivo (
    comprobante_id bigint      PRIMARY KEY REFERENCES comprobante(id),
    nombre         varchar(60) NOT NULL,
    xml            bytea       NOT NULL,
    firmado_en     timestamptz NOT NULL,
    cdr            bytea,
    cdr_en         timestamptz
);

-- En duda: no se sabe si SUNAT lo recibió. Sigue ENVIADO (en cola, vigente para su venta) y se
-- resuelve consultando a SUNAT; mientras tanto no se reenvía.
ALTER TABLE comprobante ADD COLUMN en_duda_desde timestamptz;
