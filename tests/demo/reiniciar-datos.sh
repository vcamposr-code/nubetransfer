#!/bin/bash
# Deja la base de datos lista para la demo: solo las cuentas 1 a 5 con su saldo inicial,
# sin transferencias, movimientos ni eventos de auditoria. BORRA los datos de prueba.
# Ejecutar en la EC2 App (Session Manager):  bash ~/nubetransfer/tests/demo/reiniciar-datos.sh
# Antes de usarlo conviene sacar un snapshot de la RDS si hay datos que se quieran conservar.
set -e
read -r -p "Esto BORRA todas las transferencias y deja solo las cuentas 1 a 5. Escribe SI para continuar: " r
[ "$r" = "SI" ] || { echo "Cancelado."; exit 1; }
set -a; source <(sudo cat /opt/nubetransfer/.env.aws); set +a
q() { docker run --rm -i -e PGPASSWORD="$2" postgres:16-alpine psql -v ON_ERROR_STOP=1 -q "host=$DB_HOST port=$DB_PORT dbname=$DB_NAME user=$1 sslmode=require"; }
echo "== transferencias"
q "$TRANSFERENCIAS_DB_USER" "$TRANSFERENCIAS_DB_PASSWORD" <<'SQL'
TRUNCATE transferencias.transferencia_historial, transferencias.outbox_evento, transferencias.transferencia RESTART IDENTITY CASCADE;
SELECT count(*) AS transferencias FROM transferencias.transferencia;
SQL
echo "== auditoria"
q "$AUDITORIA_DB_USER" "$AUDITORIA_DB_PASSWORD" <<'SQL'
TRUNCATE auditoria.evento_procesado RESTART IDENTITY;
SELECT count(*) AS eventos FROM auditoria.evento_procesado;
SQL
echo "== cuentas"
q "$CUENTAS_DB_USER" "$CUENTAS_DB_PASSWORD" <<'SQL'
BEGIN;
DELETE FROM cuentas.movimiento;
DELETE FROM cuentas.cuenta WHERE id > 5;
UPDATE cuentas.cuenta SET
  titular = CASE id WHEN 5 THEN 'Cliente Demo E' ELSE titular END,
  saldo_inicial = CASE id WHEN 1 THEN 100000 WHEN 2 THEN 50000 WHEN 3 THEN 1000 WHEN 4 THEN 10000 ELSE 200000 END,
  saldo         = CASE id WHEN 1 THEN 100000 WHEN 2 THEN 50000 WHEN 3 THEN 1000 WHEN 4 THEN 10000 ELSE 200000 END,
  estado = CASE id WHEN 4 THEN 'BLOQUEADA' ELSE 'ACTIVA' END,
  version = 0;
SELECT setval(pg_get_serial_sequence('cuentas.cuenta', 'id'), 5);
SELECT setval(pg_get_serial_sequence('cuentas.movimiento', 'id'), 1, false);
COMMIT;
SELECT id, numero, titular, saldo, estado FROM cuentas.cuenta ORDER BY id;
SELECT count(*) AS movimientos FROM cuentas.movimiento;
SQL
