# DECISIONS — cortes, simplificações e trade-offs

Este arquivo registra o que foi deliberadamente deixado de fora ou simplificado, e por quê.

## Cortes de escopo
| Corte | Por quê | O que faria em produção |
|---|---|---|
| **Sem autenticação/autorização** | Não agrega à avaliação do motor e da integridade; o custo seria alto para um case. | OAuth2/OIDC (Spring Security resource server), perfis operador/aprovador e o usuário gravado em cada evento de auditoria. |
| **Provedor de câmbio mockado** (`MockExternalExchangeRateClient`) | O enunciado permite; o valor está na política (vigência, idade máxima, fallback, recusa) e na resiliência, não no cliente HTTP. | Cliente HTTP real (PTAX/Bloomberg) atrás da mesma porta `ExternalExchangeRateProvider`. |
| **Apenas Duplicata e Cheque** | São os tipos do enunciado; criar tipos extras seria volume sem propósito. | Um tipo novo é um valor no enum mais uma classe `PricingStrategy` (o resolver falha no startup se faltar). |
| **Título sempre em BRL** | É o cenário descrito ("título em BRL, pagamento em USD"). | Títulos em moeda estrangeira exigiriam conversão na entrada e uma política de cotação própria. |
| **Sem liquidação parcial, estorno ou cancelamento** | Fora do fluxo pedido. Como a liquidação é imutável, um estorno seria um **novo** lançamento (contrapartida), nunca um UPDATE. | Tabela de eventos de estorno ligada à liquidação original. |
| **Sem maker-checker / limites por cedente** | São regras de negócio não especificadas (ver perguntas no SPEC). | Estado `APPROVED` entre `PENDING` e `SETTLED`. |
| **Sem EDA/outbox** | Um monolito modular com uma transação ACID é a forma mais simples e correta para este volume. | Outbox transacional publicando `ReceivableSettled` para contabilidade/tesouraria. |
| **Sem job de limpeza do `idempotency_record`** | Irrelevante no volume do case. | TTL (ex.: 30 dias) com job agendado; a chave natural continua protegendo depois disso. |

## Simplificações conscientes
- **Spring Boot 3.5 (não 4.x)**: priorizei uma linha estável e amplamente documentada (springdoc 2.x, Resilience4j `spring-boot3`, Jackson 2). A migração para Boot 4 (Jackson 3, Kotlin 2.2) é um passo isolado.
- **Chamada ao provedor de câmbio dentro da transação da liquidação**: só ocorre quando a cotação armazenada está vencida, e é limitada por timeout de 2 s × 3 tentativas. Buscar fora da transação quebraria o replay idempotente (um retry após sucesso receberia 503 em vez da resposta original). Em alta escala, a cotação seria atualizada por um job e a liquidação só leria do banco.
- **Optimistic locking em vez de `SELECT FOR UPDATE`**: a contenção por recebível é baixíssima (normalmente um operador por título). O perdedor recebe 409 e reconsulta, sem segurar locks durante a precificação.
- **Entidades JPA nas camadas de infraestrutura, usadas direto pelos serviços de aplicação**: evitei uma camada de mapeamento domínio↔entidade que só copiaria campos. As regras de cálculo (motor, Strategy, prazo, conversão) ficam em `domain` sem dependência de persistência.
- **Extrato sem JOIN**: a liquidação guarda o snapshot do cedente (também exigido pela auditoria), então o relatório lê uma única tabela com índices dedicados.
- **Testes de integração pulados sem Docker localmente**: no CI (GitHub Actions) eles sempre rodam. Durante o desenvolvimento também foram executados contra um Postgres 16 embarcado.

## Riscos conhecidos
- O registro `IN_PROGRESS` órfão (processo morre no meio) só é retomado após 2 minutos; até lá, a mesma chave recebe 409 `REQUEST_IN_PROGRESS`.
- A métrica de liquidações é incrementada após o commit, no mesmo processo. Uma queda entre o commit e o incremento perde uma contagem (aceitável para métrica operacional; a fonte de verdade é o banco).
