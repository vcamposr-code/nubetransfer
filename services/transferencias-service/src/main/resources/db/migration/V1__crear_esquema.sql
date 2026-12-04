-- Esquema transferencias (duenio: transferencias-service)
CREATE TABLE transferencia (
    id               UUID PRIMARY KEY,
    idempotency_key  VARCHAR(64)   NOT NULL,
    hash_solicitud   VARCHAR(64)   NOT NULL,
    origen_id        BIGINT        NOT NULL,
    destino_id       BIGINT        NOT NULL,
    monto            NUMERIC(15,2) NOT NULL,
    estado           VARCHAR(20)   NOT NULL,
    motivo           VARCHAR(300),
    codigo_error     VARCHAR(40),
    intentos         INTEGER       NOT NULL DEFAULT 0,
    version          BIGINT        NOT NULL DEFAULT 0,
    creada_en        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actualizada_en   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uk_transferencia_idempotency UNIQUE (idempotency_key),   -- idempotencia de la API publica
    CONSTRAINT ck_transferencia_monto CHECK (monto > 0),
    CONSTRAINT ck_transferencia_cuentas CHECK (origen_id <> destino_id),
    CONSTRAINT ck_transferencia_estado CHECK (estado IN ('CREADA','DEBITADA','COMPLETADA','RECHAZADA',
        'EN_VERIFICACION','COMPENSANDO','COMPENSADA','REQUIERE_REVISION'))
);
CREATE INDEX ix_transferencia_estado ON transferencia (estado, actualizada_en);
CREATE INDEX ix_transferencia_origen ON transferencia (origen_id);
CREATE INDEX ix_transferencia_destino ON transferencia (destino_id);

CREATE TABLE transferencia_historial (
    id                BIGSERIAL PRIMARY KEY,
    transferencia_id  UUID        NOT NULL REFERENCES transferencia(id),
    estado_anterior   VARCHAR(20),
    estado_nuevo      VARCHAR(20) NOT NULL,
    motivo            VARCHAR(300),
    ocurrido_en       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_historial_transferencia ON transferencia_historial (transferencia_id, id);

-- Transactional Outbox: el evento se guarda en la MISMA transaccion que el cambio de estado
CREATE TABLE outbox_evento (
    id            UUID PRIMARY KEY,               -- = eventId (lo usa auditoria para deduplicar)
    agregado_id   UUID        NOT NULL,           -- id de la transferencia
    tipo          VARCHAR(40) NOT NULL,
    payload       JSONB       NOT NULL,
    estado        VARCHAR(10) NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','PUBLICADO')),
    creado_en     TIMESTAMPTZ NOT NULL DEFAULT now(),
    publicado_en  TIMESTAMPTZ
);
CREATE INDEX ix_outbox_estado ON outbox_evento (estado, creado_en);
