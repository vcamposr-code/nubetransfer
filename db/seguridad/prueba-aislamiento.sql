-- Evidencia: conectado como transferencias_app, intentar leer la tabla de cuentas debe fallar.
-- psql "host=$DB_HOST dbname=nubetransfer user=transferencias_app sslmode=require" -f prueba-aislamiento.sql
\set ON_ERROR_STOP off
SELECT current_user, current_setting('search_path');
SELECT * FROM cuentas.cuenta LIMIT 1;   -- esperado: ERROR: permission denied for schema cuentas
UPDATE cuentas.cuenta SET saldo = 999999 WHERE id = 1;  -- esperado: ERROR: permission denied
