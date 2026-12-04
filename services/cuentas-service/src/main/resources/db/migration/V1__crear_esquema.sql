-- Esquema cuentas (duenio: cuentas-service)
CREATE TABLE cuenta (
    id             BIGSERIAL PRIMARY KEY,
    numero         VARCHAR(20)    NOT NULL UNIQUE,
    titular        VARCHAR(100)   NOT NULL,
    saldo_inicial  NUMERIC(15,2)  NOT NULL CHECK (saldo_inicial >= 0),
    saldo          NUMERIC(15,2)  NOT NULL,
    estado         VARCHAR(10)    NOT NULL DEFAULT 'ACTIVA',
    version        BIGINT         NOT NULL DEFAULT 0,
    creada_en      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT ck_cuenta_saldo_no_negativo CHECK (saldo >= 0),      -- ultima barrera contra saldos negativos
    CONSTRAINT ck_cuenta_estado CHECK (estado IN ('ACTIVA', 'BLOQUEADA'))
);

CREATE TABLE movimiento (
    id                BIGSERIAL PRIMARY KEY,
    cuenta_id         BIGINT        NOT NULL REFERENCES cuenta(id),
    tipo              VARCHAR(10)   NOT NULL CHECK (tipo IN ('DEBITO', 'CREDITO', 'REVERSA')),
    monto             NUMERIC(15,2) NOT NULL CHECK (monto > 0),
    operacion_id      VARCHAR(64)   NOT NULL,
    transferencia_id  UUID,
    saldo_resultante  NUMERIC(15,2) NOT NULL,
    creado_en         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uk_movimiento_operacion UNIQUE (operacion_id)       -- idempotencia entre servicios
);
CREATE INDEX ix_movimiento_cuenta ON movimiento (cuenta_id, creado_en);
CREATE INDEX ix_movimiento_transferencia ON movimiento (transferencia_id);
