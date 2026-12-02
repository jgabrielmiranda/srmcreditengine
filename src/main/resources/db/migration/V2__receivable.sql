CREATE TABLE receivable (
    id                UUID PRIMARY KEY,
    type              VARCHAR(40)    NOT NULL,
    document_number   VARCHAR(60)    NOT NULL,
    assignor_name     VARCHAR(200)   NOT NULL,
    assignor_document VARCHAR(14)    NOT NULL,
    debtor_name       VARCHAR(200)   NOT NULL,
    debtor_document   VARCHAR(14)    NOT NULL,
    face_value        NUMERIC(19, 2) NOT NULL,
    due_date          DATE           NOT NULL,
    status            VARCHAR(20)    NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL,
    updated_at        TIMESTAMPTZ    NOT NULL,
    version           BIGINT         NOT NULL,
    CONSTRAINT ck_receivable_face_value_positive CHECK (face_value > 0),
    CONSTRAINT ck_receivable_status CHECK (status IN ('PENDING', 'SETTLED')),
    -- Chave natural: o mesmo título do mesmo cedente não pode ser cedido duas vezes,
    -- mesmo que o cliente envie Idempotency-Keys diferentes.
    CONSTRAINT uk_receivable_natural_key UNIQUE (type, document_number, assignor_document)
);

CREATE INDEX ix_receivable_status_due_date ON receivable (status, due_date);
CREATE INDEX ix_receivable_assignor_document ON receivable (assignor_document);
CREATE INDEX ix_receivable_created_at ON receivable (created_at DESC);

-- Auditabilidade: o recebível nunca é apagado e, uma vez cadastrado, só pode mudar de status
-- (PENDING -> SETTLED). Dados do título são imutáveis, mesmo via SQL manual.
CREATE FUNCTION guard_receivable_update() RETURNS trigger AS $$
BEGIN
    IF NEW.type IS DISTINCT FROM OLD.type
        OR NEW.document_number IS DISTINCT FROM OLD.document_number
        OR NEW.assignor_name IS DISTINCT FROM OLD.assignor_name
        OR NEW.assignor_document IS DISTINCT FROM OLD.assignor_document
        OR NEW.debtor_name IS DISTINCT FROM OLD.debtor_name
        OR NEW.debtor_document IS DISTINCT FROM OLD.debtor_document
        OR NEW.face_value IS DISTINCT FROM OLD.face_value
        OR NEW.due_date IS DISTINCT FROM OLD.due_date
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Dados do recebível % são imutáveis', OLD.id USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.status = 'SETTLED' THEN
        RAISE EXCEPTION 'Recebível % já liquidado não pode ser alterado', OLD.id USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_receivable_guard_update
    BEFORE UPDATE ON receivable
    FOR EACH ROW EXECUTE FUNCTION guard_receivable_update();

CREATE TRIGGER trg_receivable_no_delete
    BEFORE DELETE ON receivable
    FOR EACH ROW EXECUTE FUNCTION prevent_mutation();
