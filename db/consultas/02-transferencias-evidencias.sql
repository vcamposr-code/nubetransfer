-- Evidencias del esquema transferencias. Conectarse como transferencias_app:
--   PGPASSWORD="$TRANSFERENCIAS_DB_PASSWORD" psql "host=$DB_HOST dbname=nubetransfer user=transferencias_app sslmode=require" -f db/consultas/02-transferencias-evidencias.sql

\echo '== 1) Transferencias por estado'
SELECT estado, count(*) FROM transferencia GROUP BY estado ORDER BY estado;

\echo '== 2) Ultimas transferencias'
SELECT id, idempotency_key, origen_id, destino_id, monto, estado, codigo_error, intentos, creada_en
FROM transferencia ORDER BY creada_en DESC LIMIT 10;

\echo '== 3) Historial de la Saga de las ultimas 3 transferencias'
SELECT h.transferencia_id, h.estado_anterior, h.estado_nuevo, h.motivo, h.ocurrido_en
FROM transferencia_historial h
WHERE h.transferencia_id IN (SELECT id FROM transferencia ORDER BY creada_en DESC LIMIT 3)
ORDER BY h.transferencia_id, h.id;

\echo '== 4) Idempotency-Key unica: no hay dos transferencias con la misma clave (0 filas)'
SELECT idempotency_key, count(*) FROM transferencia GROUP BY idempotency_key HAVING count(*) > 1;

\echo '== 5) Outbox: eventos y si ya se publicaron en SQS'
SELECT id AS event_id, tipo, agregado_id AS transfer_id, estado, creado_en, publicado_en
FROM outbox_evento ORDER BY creado_en DESC LIMIT 10;
