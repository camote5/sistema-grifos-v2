-- V10: corregir errores de configuración y registrar quién cambió qué.
-- Diseño: docs/v2/backend.md, sección 4.11.
--
-- Una isla, surtidor, manguera, tanque o combustible mal registrado se puede modificar o eliminar
-- solo dentro de la primera hora y mientras no tenga movimientos. creado_en marca ese plazo; los
-- registros que ya existían toman la fecha de esta migración.
ALTER TABLE isla     ADD COLUMN creado_en timestamptz NOT NULL DEFAULT now();
ALTER TABLE surtidor ADD COLUMN creado_en timestamptz NOT NULL DEFAULT now();
ALTER TABLE manguera ADD COLUMN creado_en timestamptz NOT NULL DEFAULT now();
ALTER TABLE tanque   ADD COLUMN creado_en timestamptz NOT NULL DEFAULT now();
ALTER TABLE producto ADD COLUMN creado_en timestamptz NOT NULL DEFAULT now();

-- Historial de cambios de la configuración: cada alta, modificación y eliminación, con el estado
-- antes y después. Sin FK a la entidad: lo eliminado ya no existe y su rastro debe quedar.
CREATE TABLE historial_configuracion (
    id          bigserial    PRIMARY KEY,
    fecha_hora  timestamptz  NOT NULL DEFAULT now(),
    usuario_id  integer      NOT NULL REFERENCES usuario (id),
    entidad     varchar(10)  NOT NULL CHECK (entidad IN ('ISLA', 'SURTIDOR', 'MANGUERA', 'TANQUE', 'PRODUCTO')),
    entidad_id  integer      NOT NULL,
    accion      varchar(10)  NOT NULL CHECK (accion IN ('CREAR', 'MODIFICAR', 'ELIMINAR')),
    descripcion varchar(150) NOT NULL,
    antes       jsonb,
    despues     jsonb,
    CHECK (accion = 'CREAR' OR antes IS NOT NULL),
    CHECK (accion = 'ELIMINAR' OR despues IS NOT NULL)
);
CREATE INDEX ix_historial_configuracion_fecha ON historial_configuracion (fecha_hora DESC);
CREATE INDEX ix_historial_configuracion_entidad ON historial_configuracion (entidad, entidad_id);
