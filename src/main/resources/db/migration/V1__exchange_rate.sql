-- Função genérica de imutabilidade: aplicada a toda tabela cujo registro é evidência de auditoria.
-- Garante no banco (não só na aplicação) que UPDATE/DELETE não acontecem, nem por SQL manual.
CREATE FUNCTION prevent_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Tabela % é imutável: % não é permitido', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;

-- Cotações: cada linha é uma vigência. Corrigir uma cotação = registrar nova vigência.
-- rate = quantidade de quote_currency por 1 base_currency (USD/BRL 5.4321 => 1 USD = 5,4321 BRL).
CREATE TABLE exchange_rate (
    id             UUID PRIMARY KEY,
    base_currency  VARCHAR(3)     NOT NULL,
    quote_currency VARCHAR(3)     NOT NULL,
    rate           NUMERIC(18, 8) NOT NULL,
    effective_at   TIMESTAMPTZ    NOT NULL,
    source         VARCHAR(20)    NOT NULL,
    created_at     TIMESTAMPTZ    NOT NULL,
    CONSTRAINT ck_exchange_rate_positive CHECK (rate > 0),
    CONSTRAINT ck_exchange_rate_pair CHECK (base_currency <> quote_currency)
);

CREATE INDEX ix_exchange_rate_pair_effective
    ON exchange_rate (base_currency, quote_currency, effective_at DESC, created_at DESC);

CREATE TRIGGER trg_exchange_rate_immutable
    BEFORE UPDATE OR DELETE ON exchange_rate
    FOR EACH ROW EXECUTE FUNCTION prevent_mutation();

INSERT INTO exchange_rate (id, base_currency, quote_currency, rate, effective_at, source, created_at)
VALUES (gen_random_uuid(), 'USD', 'BRL', 5.43210000, now(), 'SEED', now());
