-- Una cuenta "eliminada" desde la pagina queda CERRADA: no se borra la fila para no perder
-- su historial de movimientos (trazabilidad). Una cuenta CERRADA no puede enviar ni recibir dinero.
ALTER TABLE cuenta DROP CONSTRAINT ck_cuenta_estado;
ALTER TABLE cuenta ADD CONSTRAINT ck_cuenta_estado CHECK (estado IN ('ACTIVA', 'BLOQUEADA', 'CERRADA'));
