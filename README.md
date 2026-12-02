# SRM Credit Engine — API

Backend do **SRM Credit Engine**, a plataforma de cessão de crédito multimoedas (BRL/USD) da mesa de operações de um FIDC. Ele:

- **precifica** recebíveis (deságio por tipo, via padrão Strategy) com precisão decimal exata;
- **gerencia o câmbio** USD/BRL com vigência e histórico imutável;
- **cadastra** recebíveis de forma **idempotente**;
- **liquida** recebíveis numa transação ACID, idempotente, com optimistic locking e **registro imutável auditável**;
- expõe o **extrato** analítico de liquidações.

O frontend (painel do operador) fica em [`srmcreditenginefront`](https://github.com/jgabrielmiranda/srmcreditenginefront).

| Documento | Conteúdo |
|---|---|
| [SPEC.md](SPEC.md) | Premissas, perguntas ao negócio, decisões numéricas e critérios de aceite |
| [REVIEW.md](REVIEW.md) | Code review do Anexo A |
| [DECISIONS.md](DECISIONS.md) | Cortes e trade-offs |
| [AI_USAGE.md](AI_USAGE.md) | Como a IA foi usada e verificada |
| [docs/architecture.md](docs/architecture.md) | C4 (níveis 1 e 2), sequência da liquidação e diagrama ER |

## Stack (e por quê)
| | Escolha | Justificativa |
|---|---|---|
| Linguagem | **Kotlin 1.9 / JVM 21** | Tipagem forte com null-safety; `BigDecimal` nativo da JVM; `sealed class` torna o mapeamento de erros exaustivo em tempo de compilação. |
| Framework | **Spring Boot 3.5** | Ecossistema maduro para transações declarativas, validação, Actuator/Micrometer e OpenAPI. |
| Build | **Gradle Kotlin DSL** (wrapper 8.14) | Build script tipado na mesma linguagem; não precisa de Gradle instalado. |
| Banco | **PostgreSQL 16** + Flyway | ACID, `NUMERIC` exato, `ON CONFLICT` (idempotência), triggers (imutabilidade), `JSONB` (auditoria). |
| Resiliência | Resilience4j | Timeout, retry e circuit breaker no provedor de câmbio. |
| Testes | JUnit 5, MockK, Testcontainers | Golden cases, unitários de borda e integração contra Postgres real. |

## Como rodar

Pré-requisitos: **JDK 21** e **Docker** (não precisa de Gradle: use o wrapper).

### Opção A: tudo em containers
```bash
docker compose --profile app up --build
```

### Opção B: banco em container e API local (desenvolvimento)
```bash
docker compose up -d postgres
./gradlew bootRun            # Windows: .\gradlew.bat bootRun
```

A API sobe em `http://localhost:8080`:
- **Swagger UI:** http://localhost:8080/swagger-ui.html (contrato em `/v3/api-docs`)
- **Health:** http://localhost:8080/actuator/health
- **Métricas:** http://localhost:8080/actuator/prometheus

O Flyway cria o schema e semeia uma cotação USD/BRL de 5,4321 na primeira subida.

### Testes
```bash
./gradlew test               # unitários + golden cases + integração (precisa de Docker)
./gradlew ktlintCheck        # lint
```
Sem Docker, os testes de integração são **pulados** (não falham); no CI eles sempre rodam.

## Configuração
| Variável / propriedade | Padrão | Descrição |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/creditengine`, `creditengine`, `creditengine` | Conexão com o banco |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000` | Origem do painel |
| `pricing.base-monthly-rate` | `0.0100` | Taxa base mensal (fração) |
| `fx.max-stale-rate-age` | `PT24H` | Idade máxima da cotação para liquidar |
| `FX_EXTERNAL_ENABLED` | `true` | Habilita o provedor externo (mock) |
| `FX_MOCK_FAILURE_RATE` | `0.0` | Taxa de falha simulada do provedor (0 a 1) |
| `LOG_FORMAT` | `logstash` | Logs estruturados JSON (`ecs`, `gelf` ou `logstash`) |

## API (resumo, `/api/v1`)
| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/pricing/simulations` | Simula VP, deságio e valor na moeda de pagamento (stateless) |
| `GET` | `/receivable-types` | Tipos e taxas (base + spread) |
| `POST` | `/exchange-rates` | Nova vigência de cotação |
| `GET` | `/exchange-rates/current` · `/exchange-rates` | Cotação vigente · histórico paginado |
| `POST` | `/receivables` | Cadastro **idempotente** (header `Idempotency-Key`) |
| `GET` | `/receivables` · `/receivables/{id}` | Consulta paginada com filtros · detalhe |
| `GET` | `/receivables/{id}/audit-trail` | Trilha de auditoria |
| `POST` | `/receivables/{id}/settlements` | Liquidação **idempotente** (header `Idempotency-Key`) |
| `GET` | `/receivables/{id}/settlement` | Liquidação do recebível |
| `GET` | `/settlements/statement` | Extrato por período, cedente e moeda, com totais por moeda |

Contrato de erro: `application/problem+json` (RFC 7807) com `code` estável (`DUPLICATE_RECEIVABLE`, `ALREADY_SETTLED`, `CONCURRENT_MODIFICATION`, `IDEMPOTENCY_KEY_REUSED`, `FX_RATE_UNAVAILABLE`, `VALIDATION_ERROR`…), `errors[]` por campo e `correlationId`.

### Exemplo (golden case C1)
```bash
curl -s -X POST localhost:8080/api/v1/pricing/simulations -H 'Content-Type: application/json' \
  -d '{"type":"DUPLICATA_MERCANTIL","faceValue":"100000.00","dueDate":"2027-03-02","paymentCurrency":"BRL"}'

KEY=$(uuidgen)
curl -s -X POST localhost:8080/api/v1/receivables -H 'Content-Type: application/json' -H "Idempotency-Key: $KEY" \
  -d '{"type":"DUPLICATA_MERCANTIL","documentNumber":"DM-001","assignorName":"Cedente SA","assignorDocument":"12345678000190",
       "debtorName":"Sacado Ltda","debtorDocument":"98765432000110","faceValue":"100000.00","dueDate":"2027-03-02"}'
# Repetir o mesmo comando devolve o mesmo recebível com "Idempotent-Replayed: true".
```

## Design
- **Camadas:** `api` (HTTP, DTOs, erros) → `application` (casos de uso, transações) → `domain` (regras puras: `PricingEngine`, `PricingStrategy`, `TermCalculator`, `CurrencyConverter`, `MoneyPolicy`) e `infrastructure` (JPA, SQL nativo, provedor de câmbio). O extrato atalha direto para SQL nativo.
- **Strategy:** cada `ReceivableType` tem uma `PricingStrategy` (`@Component`). O `PricingStrategyResolver` falha no startup se um tipo ficar sem regra ou tiver regra duplicada.
- **Precisão:** `BigDecimal`/`DECIMAL128` no cálculo, HALF_EVEN com 2 casas só no resultado final, `NUMERIC` no banco e **string** no JSON.
- **Idempotência:** `Idempotency-Key` (claim por `INSERT ... ON CONFLICT`, replay da resposta, 422 se o payload diverge) mais a chave natural única do título.
- **Concorrência:** `@Version` no recebível (flush antes de gravar a liquidação) e `UNIQUE(receivable_id)`.
- **Auditoria:** liquidação com snapshot completo e cotação usada; eventos append-only; imutabilidade por **trigger** no banco.
- **Observabilidade:** logs JSON com `correlationId` (header `X-Correlation-Id`) e métricas `credit_engine_settlements_total{currency,type}`, `credit_engine_pricing_seconds` e `credit_engine_fx_provider_failures_total`.

## Estratégia de branching: GitHub Flow
`main` sempre liberável e protegida; uma branch curta por funcionalidade (`feat/*`, `fix/*`, `ci/*`, `docs/*`); PR com CI verde e descrição do **porquê**; merge na `main`; deploy contínuo a partir dela.

**Por que serve a este contexto:** um time pequeno com um único artefato implantável e entrega contínua não ganha nada com as branches de release/hotfix do Git Flow, que só adicionariam merges e divergência. Trunk-based puro (commits direto na `main`) perderia o PR como ponto obrigatório de revisão, essencial em código que movimenta dinheiro.
