# Arquitetura

## C4 — Nível 1 (Contexto)

```mermaid
flowchart LR
    operador(["Operador da mesa"])
    front["SRM Credit Engine Front<br/>Next.js"]
    api["SRM Credit Engine API<br/>Kotlin / Spring Boot"]
    fx[("Provedor de câmbio<br/>externo - mock")]
    obs["Prometheus / agregador de logs"]

    operador -->|simula, cadastra, liquida, consulta| front
    front -->|REST/JSON, Idempotency-Key| api
    api -->|cotação USD/BRL quando a armazenada vence| fx
    obs -->|scrape /actuator/prometheus, logs JSON| api
```

## C4 — Nível 2 (Containers)

```mermaid
flowchart TB
    subgraph Browser
        spa["Next.js App Router<br/>TanStack Query + RHF/zod"]
    end
    subgraph Backend["API (processo único)"]
        web["api: controllers, DTOs,<br/>GlobalExceptionHandler RFC 7807"]
        app["application: casos de uso<br/>Simulação, Cadastro, Liquidação,<br/>Câmbio, Idempotência, Auditoria"]
        dom["domain: PricingEngine + Strategies,<br/>TermCalculator, CurrencyConverter, MoneyPolicy"]
        infra["infrastructure: JPA, SQL nativo (extrato,<br/>idempotência, auditoria), FX resiliente"]
        web --> app --> dom
        app --> infra
    end
    db[("PostgreSQL 16<br/>Flyway, triggers de imutabilidade")]
    fx[("Provedor FX mock<br/>timeout + retry + circuit breaker")]

    spa -->|HTTPS JSON| web
    infra --> db
    infra --> fx
```

## Fluxo da liquidação (uma transação)

```mermaid
sequenceDiagram
    participant F as Front
    participant C as Controller
    participant I as IdempotencyService
    participant S as SettlementService
    participant DB as Postgres
    F->>C: POST /receivables/{id}/settlements (Idempotency-Key)
    C->>I: execute(key, hash(payload))
    I->>DB: INSERT idempotency_record ON CONFLICT DO NOTHING (tx própria)
    alt chave já concluída
        I-->>F: 201 + resposta original (Idempotent-Replayed: true)
    end
    I->>S: BEGIN
    S->>DB: SELECT receivable (version)
    S->>S: cotação vigente (ou provedor externo), reprecificação
    S->>DB: UPDATE receivable SET status=SETTLED WHERE version=? (optimistic lock)
    S->>DB: INSERT settlement (snapshot imutável)
    S->>DB: INSERT receivable_audit_event
    I->>DB: UPDATE idempotency_record = COMPLETED
    I->>DB: COMMIT
    C-->>F: 201 Created
```

## Modelo de dados (ER)

```mermaid
erDiagram
    RECEIVABLE ||--o| SETTLEMENT : "liquidado por (0..1)"
    RECEIVABLE ||--o{ RECEIVABLE_AUDIT_EVENT : "registra"
    EXCHANGE_RATE ||--o{ SETTLEMENT : "cotação usada"

    RECEIVABLE {
        uuid id PK
        varchar type "UK natural (type, document_number, assignor_document)"
        varchar document_number
        varchar assignor_name
        varchar assignor_document
        varchar debtor_name
        varchar debtor_document
        numeric face_value "19,2"
        date due_date
        varchar status "PENDING | SETTLED"
        bigint version "optimistic lock"
        timestamptz created_at
        timestamptz updated_at
    }
    SETTLEMENT {
        uuid id PK
        uuid receivable_id FK "UNIQUE"
        int term_months
        numeric base_monthly_rate "12,6"
        numeric monthly_spread "12,6"
        numeric present_value_brl "19,2"
        numeric discount_brl "19,2"
        varchar payment_currency
        numeric payment_amount "19,2"
        uuid fx_rate_id FK
        numeric fx_rate "18,8"
        varchar idempotency_key
        timestamptz settled_at
    }
    EXCHANGE_RATE {
        uuid id PK
        varchar base_currency "USD"
        varchar quote_currency "BRL"
        numeric rate "18,8"
        timestamptz effective_at
        varchar source "SEED | MANUAL | EXTERNAL_PROVIDER"
    }
    RECEIVABLE_AUDIT_EVENT {
        uuid id PK
        uuid receivable_id FK
        varchar event_type
        jsonb payload "snapshot"
        varchar idempotency_key
        varchar correlation_id
        timestamptz occurred_at
    }
    IDEMPOTENCY_RECORD {
        varchar idempotency_key PK
        varchar scope
        char request_hash "SHA-256"
        varchar status "IN_PROGRESS | COMPLETED"
        jsonb response_body
        uuid resource_id
    }
```

Imutabilidade garantida no banco: `settlement`, `receivable_audit_event` e `exchange_rate` rejeitam UPDATE/DELETE (`prevent_mutation()`); `receivable` rejeita DELETE e só aceita a mudança de `status/version/updated_at` enquanto `PENDING` (`guard_receivable_update()`).
