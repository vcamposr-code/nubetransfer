-- Evidencias del esquema auditoria. Conectarse como auditoria_app:
--   PGPASSWORD="$AUDITORIA_DB_PASSWORD" psql "host=$DB_HOST dbname=nubetransfer user=auditoria_app sslmode=require" -f db/consultas/03-auditoria-evidencias.sql

\echo '== 1) Eventos recibidos desde SQS (veces_recibido > 1 = llego duplicado y se ignoro)'
SELECT event_id, tipo, transferencia_id, veces_recibido, recibido_en, ultima_vez_en
FROM evento_procesado ORDER BY recibido_en DESC LIMIT 15;

\echo '== 2) Duplicados detectados'
SELECT count(*) AS eventos_con_duplicado, COALESCE(sum(veces_recibido - 1), 0) AS mensajes_ignorados
FROM evento_procesado WHERE veces_recibido > 1;
