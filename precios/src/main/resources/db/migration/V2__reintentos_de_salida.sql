-- Reintentos de la bandeja de salida: el notificador no vuelve a probar un evento antes de esta hora.
ALTER TABLE evento_salida ADD COLUMN proximo_intento timestamptz;
