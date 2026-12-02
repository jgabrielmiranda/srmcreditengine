-- Liquidação: evidência imutável do pagamento ao cedente.
-- Guarda o snapshot completo do cálculo (taxas, prazo, VP, deságio) e a cotação EFETIVAMENTE usada,
-- para que a liquidação seja reproduzível mesmo que regras e cotações mudem depois.
CREATE TABLE settlement (
    id                   UUID PRIMARY KEY,
    receivable_id        UUID           NOT NULL REFERENCES receivable (id),
    receivable_type      VARCHAR(40)    NOT NULL,
    assignor_name        VARCHAR(200)   NOT NULL,
    assignor_document    VARCHAR(14)    NOT NULL,
    operation_date       DATE           NOT NULL,
    due_date             DATE           NOT NULL,
    term_months          INTEGER        NOT NULL,
    face_value           NUMERIC(19, 2) NOT NULL,
    base_monthly_rate    NUMERIC(12, 6) NOT NULL,
    monthly_spread       NUMERIC(12, 6) NOT NULL,
    monthly_rate         NUMERIC(12, 6) NOT NULL,
    present_value_brl    NUMERIC(19, 2) NOT NULL,
    discount_brl         NUMERIC(19, 2) NOT NULL,
    payment_currency     VARCHAR(3)     NOT NULL,
    payment_amount       NUMERIC(19, 2) NOT NULL,
    fx_rate_id           UUID REFERENCES exchange_rate (id),
    fx_rate              NUMERIC(18, 8),
    fx_rate_effective_at TIMESTAMPTZ,
    idempotency_key      VARCHAR(100)   NOT NULL,
    settled_at           TIMESTAMPTZ    NOT NULL,
    -- Última barreira contra liquidação dupla, independente da aplicação.
    CONSTRAINT uk_settlement_receivable UNIQUE (receivable_id),
    CONSTRAINT ck_settlement_values CHECK (present_value_brl > 0 AND payment_amount > 0 AND present_value_brl + discount_brl = face_value),
    CONSTRAINT ck_settlement_fx CHECK (
        (payment_currency = 'BRL' AND fx_rate IS NULL AND fx_rate_id IS NULL)
        OR (payment_currency <> 'BRL' AND fx_rate IS NOT NULL AND fx_rate_id IS NOT NULL AND fx_rate_effective_at IS NOT NULL)
    )
);

-- Índices do extrato (filtro por período, cedente e moeda).
CREATE INDEX ix_settlement_settled_at ON settlement (settled_at DESC);
CREATE INDEX ix_settlement_assignor_settled_at ON settlement (assignor_document, settled_at DESC);
CREATE INDEX ix_settlement_currency_settled_at ON settlement (payment_currency, settled_at DESC);

CREATE TRIGGER trg_settlement_immutable
    BEFORE UPDATE OR DELETE ON settlement
    FOR EACH ROW EXECUTE FUNCTION prevent_mutation();
