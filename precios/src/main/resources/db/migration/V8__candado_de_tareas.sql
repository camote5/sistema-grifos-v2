-- Candado de las tareas programadas (ShedLock). ms-precios corre en dos máquinas (app-a y app-b) y las dos programan:
-- antes de cada pasada, la tarea toma su fila aquí y la otra máquina se la salta. Si la máquina que la tiene se cae,
-- el candado vence solo a los lockAtMostFor de la tarea (Programacion.java). Los nombres de columna son los de ShedLock.
CREATE TABLE shedlock (
    name       varchar(64)  PRIMARY KEY,
    lock_until timestamptz  NOT NULL,
    locked_at  timestamptz  NOT NULL,
    locked_by  varchar(255) NOT NULL
);
