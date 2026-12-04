-- Esquema auditoria (duenio: auditoria-service)
-- La PK event_id impide procesar dos veces el mismo evento (SQS entrega "al menos una vez").
CREATE TABLE evento_procesado (
    event_id          UUID PRIMARY KEY,
    tipo              VARCHAR(40) NOT NULL,
    transferencia_id  UUID,
    payload           JSONB       NOT NULL,
    recibido_en       TIMESTAMPTZ NOT NULL DEFAULT now(),
    ultima_vez_en     TIMESTAMPTZ NOT NULL DEFAULT now(),
    veces_recibido    INTEGER     NOT NULL DEFAULT 1
);
CREATE INDEX ix_evento_transferencia ON evento_procesado (transferencia_id);
