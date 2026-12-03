-- Un equipo que pide activarse como terminal también es novedad (docs/v2/backend.md 4.29): PetroIA le avisa al
-- administrador de la sede. Igual que el ingreso pendiente, no sale de la sede: lo resuelve su administrador.
-- El disparador de V36 solo exceptuaba «ingreso_pendiente»: se vuelve a crear con las dos excepciones.
DROP TRIGGER al_centro ON novedad;
CREATE TRIGGER al_centro AFTER INSERT ON novedad
    FOR EACH ROW WHEN (NEW.tipo NOT IN ('ingreso_pendiente', 'activacion_pendiente'))
    EXECUTE FUNCTION anotar_para_el_centro('novedad', 'id');
