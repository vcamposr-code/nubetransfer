-- Evidencias del esquema cuentas. Conectarse como cuentas_app (cada usuario solo ve su esquema):
--   source /opt/nubetransfer/.env.aws
--   PGPASSWORD="$CUENTAS_DB_PASSWORD" psql "host=$DB_HOST dbname=nubetransfer user=cuentas_app sslmode=require" -f db/consultas/01-cuentas-evidencias.sql
-- Para una sola transferencia:  ... -v tid="'<uuid-de-la-transferencia>'" -f ...

\echo '== 1) Saldos actuales (antes/despues: correr antes y despues de la demo)'
SELECT id, numero, titular, saldo_inicial, saldo, estado FROM cuenta ORDER BY id;

\echo '== 2) Ultimos movimientos (DEBITO / CREDITO / REVERSA)'
SELECT id, cuenta_id, tipo, monto, operacion_id, saldo_resultante, creado_en
FROM movimiento ORDER BY id DESC LIMIT 15;

\echo '== 3) Idempotencia: cada operacion_id aparece UNA sola vez (debe devolver 0 filas)'
SELECT operacion_id, count(*) FROM movimiento GROUP BY operacion_id HAVING count(*) > 1;

\echo '== 4) Movimientos por transferencia (una completada tiene -D y -C; una compensada tiene -D y -R)'
SELECT transferencia_id,
       string_agg(tipo || ' ' || monto::text, ', ' ORDER BY id) AS movimientos
FROM movimiento GROUP BY transferencia_id ORDER BY max(id) DESC LIMIT 10;

\echo '== 5) Invariante: saldo = saldo_inicial + creditos + reversas - debitos (columna ok debe ser true en todas)'
SELECT c.id, c.saldo,
       c.saldo_inicial
         + COALESCE(SUM(CASE WHEN m.tipo IN ('CREDITO','REVERSA') THEN m.monto END), 0)
         - COALESCE(SUM(CASE WHEN m.tipo = 'DEBITO' THEN m.monto END), 0) AS saldo_calculado,
       c.saldo = c.saldo_inicial
         + COALESCE(SUM(CASE WHEN m.tipo IN ('CREDITO','REVERSA') THEN m.monto END), 0)
         - COALESCE(SUM(CASE WHEN m.tipo = 'DEBITO' THEN m.monto END), 0) AS ok
FROM cuenta c LEFT JOIN movimiento m ON m.cuenta_id = c.id
GROUP BY c.id ORDER BY c.id;

\echo '== 6) Restricciones que protegen el saldo'
SELECT conname, pg_get_constraintdef(oid) FROM pg_constraint
WHERE conrelid IN ('cuenta'::regclass, 'movimiento'::regclass) ORDER BY conname;
