-- Registro de idempotência: uma linha por Idempotency-Key.
-- IN_PROGRESS enquanto a operação roda; COMPLETED guarda a resposta para replay.
CREATE TABLE idempotency_record (
    idempotency_key VARCHAR(100) PRIMARY KEY,
    scope           VARCHAR(120) NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    response_body   JSONB,
    resource_id     UUID,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_idempotency_status CHECK (status IN ('IN_PROGRESS', 'COMPLETED'))
);

-- Trilha de auditoria append-only do ciclo de vida de cada recebível.
-- payload guarda o snapshot dos valores no momento do evento.
CREATE TABLE receivable_audit_event (
    id              UUID PRIMARY KEY,
    receivable_id   UUID        NOT NULL REFERENCES receivable (id),
    event_type      VARCHAR(40) NOT NULL,
    payload         JSONB       NOT NULL,
    idempotency_key VARCHAR(100),
    correlation_id  VARCHAR(64),
    occurred_at     TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_audit_event_receivable ON receivable_audit_event (receivable_id, occurred_at);

CREATE TRIGGER trg_audit_event_immutable
    BEFORE UPDATE OR DELETE ON receivable_audit_event
    FOR EACH ROW EXECUTE FUNCTION prevent_mutation();
