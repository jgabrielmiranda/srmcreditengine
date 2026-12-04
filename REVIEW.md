# REVIEW: `POST /settlements` (Anexo A)

**Veredito: request changes. Rollback imediato se já estiver em produção.**
Este endpoint movimenta dinheiro e falha nas quatro garantias que um endpoint de dinheiro precisa ter:
1. **Paga o valor certo:** a fórmula está errada e usa float.
2. **Paga uma vez só:** não tem idempotência nem trata concorrência.
3. **Paga de forma consistente:** não tem transação e engole erros.
4. **Explica o que pagou:** não tem auditoria nem registra a cotação usada.

Além disso, qualquer pessoa consegue executá-lo com qualquer entrada: não há autenticação e o SQL é montado por concatenação.

Os problemas estão ordenados por **impacto de negócio**, não pela ordem em que aparecem no código. Itens 1–4 bloqueiam o merge por si só; 5–10 também bloqueiam (dinheiro errado ou acesso indevido); 11–13 podem virar follow-up com prazo, desde que 1–10 estejam resolvidos.

| # | Severidade | Problema | Consequência em produção |
|---|---|---|---|
| 1 | 🔴 Crítico | Sem idempotência e sem controle de concorrência | Pagamento em dobro |
| 2 | 🔴 Crítico | Sem transação; erros engolidos com `200 OK` | Estado inconsistente e "sucesso" falso |
| 3 | 🔴 Crítico | SQL injection | Comprometimento total da base |
| 4 | 🔴 Crítico | Taxas de 100% e 150% a.m. (unidade errada) | Todo título precificado com ~97% de deságio |
| 5 | 🟠 Alto | Sem autenticação/autorização | Qualquer cliente da rede dispara pagamento |
| 6 | 🟠 Alto | Prazo lido do cadastro, não calculado na data da liquidação | Deságio maior que o devido |
| 7 | 🟠 Alto | Ponto flutuante binário para dinheiro | Centavos divergentes, conciliação quebrada |
| 8 | 🟠 Alto | Moeda não validada | Valor em BRL pago rotulado como outra moeda |
| 9 | 🟠 Alto | Câmbio sem convenção, vigência, resiliência nem registro | Conversão invertida ou cotação velha, sem rastro |
| 10 | 🟠 Alto | Spread por ternário com fallback silencioso | Tipo novo precificado errado sem erro |
| 11 | 🟡 Médio | Liquidação não auditável | Valor pago impossível de reconstruir |
| 12 | 🟡 Médio | Bordas e erros assíncronos sem tratamento | Requisições penduradas ou processo derrubado |
| 13 | 🟢 Baixo | Semântica HTTP, operabilidade e design | Cliente sem dados; incidente sem diagnóstico |

---

### 1. 🔴 Crítico: liquidação não idempotente e sem controle de concorrência
**Problema:** nada impede liquidar o mesmo recebível duas vezes.
- Não há chave de idempotência.
- O código não verifica se o status já é `SETTLED` antes de liquidar.
- Não há lock nem constraint única em `settlements.receivable_id`.

Um retry de rede, um duplo clique ou duas abas abertas geram dois `INSERT`. Mesmo com uma checagem de status, o padrão "lê, calcula, grava" sem lock é um TOCTOU: duas requisições simultâneas leem `PENDING` e as duas pagam.

**Impacto:** pagamento em dobro ao cedente. É perda financeira direta e difícil de reaver, e é a causa raiz mais provável do incidente do Anexo B.

**Correção:**
- Header `Idempotency-Key`, com replay da resposta original e `422` quando a mesma chave chega com outro payload.
- Leitura do recebível com `version` (optimistic locking) ou `SELECT ... FOR UPDATE`, recusando com `409` se já estiver liquidado.
- `UNIQUE (receivable_id)` em `settlements` como última barreira.
- Teste com duas threads simultâneas provando que só uma liquida.

### 2. 🔴 Crítico: escrita fora de transação e erro engolido com `200 OK`
**Problema:** o `INSERT` e o `UPDATE` rodam em comandos separados, sem transação, e o `catch` vazio engole **qualquer** falha dos dois. O comentário ("o insert já rodou, então segue o jogo") só considera um dos cenários:
- **O `UPDATE` falha:** a liquidação fica gravada, o recebível continua `PENDING`, e a resposta é `200 { ok: true }`.
- **O `INSERT` falha** (constraint, conexão, deadlock): **nada é gravado**, e mesmo assim a resposta é `200 { ok: true, amount }`. O operador e qualquer sistema que dispare o pagamento a partir dessa resposta acreditam que a liquidação existe.

**Impacto:**
- O primeiro cenário **realimenta o item 1**: o recebível continua liquidável e a próxima tentativa paga de novo.
- O segundo gera pagamento sem lastro no sistema.
- Ninguém fica sabendo de nenhum dos dois, porque não há log nem erro.
- É exatamente o anti-padrão "exceção engolida ou erro respondido com `200 OK`".

**Correção:**
- `BEGIN ... COMMIT` envolvendo as duas escritas e a auditoria.
- Nenhum `catch` vazio.
- Falha resulta em rollback e resposta 5xx com corpo de erro padronizado (RFC 7807) e correlation id.

### 3. 🔴 Crítico: SQL injection
**Problema:** `receivableId` e `currency` vêm do body e são interpolados no SQL (`WHERE id = ${receivableId}`, `'${currency}'`).

**Impacto:**
- `receivableId = "1 OR 1=1"` no `UPDATE` liquida **todos** os recebíveis.
- Pelo `currency` é possível injetar qualquer comando (`'); DROP TABLE ...`).

É comprometimento total da base, explorável por qualquer pessoa que alcance o endpoint (ver item 5).

**Correção:**
- Queries parametrizadas (`$1`).
- Validação de schema da entrada: `receivableId` como UUID ou inteiro, `currency` como enum.
- Regra de lint que proíbe template string em chamadas de `db.query`.

### 4. 🔴 Crítico: fórmula com unidade errada (taxa de 100% + 150% a.m.)
**Problema:** `BASE_RATE = 1.0` e `spread = 1.5` são percentuais usados como fração. O divisor vira `(1 + 1 + 1.5)^n = 3.5^n`. Para 3 meses, R$ 100.000 vale **R$ 2.332,36** em vez de **R$ 92.859,94** (golden case C1).

**Impacto:** todo o book é precificado com deságio de ~97%. Ou o cedente é lesado, ou, se alguém "corrigir" só um lado (por exemplo, a simulação), o fundo é.

**Correção:**
- Taxas como fração decimal (`0.01`, `0.015`) em tipo decimal exato.
- Taxa base vinda de configuração versionada, não de constante no handler.
- **Testes com os golden cases**, que pegariam o erro no primeiro push.

### 5. 🟠 Alto: endpoint de dinheiro sem autenticação nem autorização
**Problema:** não há nenhuma verificação de quem está chamando nem se essa pessoa pode liquidar. O handler também não registra o autor da operação.

**Impacto:**
- Qualquer cliente que alcance a rede dispara pagamentos, inclusive um script interno com bug.
- Combinado com o item 3, a superfície de ataque é total.
- Sem o autor registrado, a auditoria (item 11) não responde "quem pagou".

**Correção:**
- Autenticação (OIDC/JWT) e autorização por papel: operador simula e cadastra; liquidação exige papel específico.
- Em operações acima de um limite, aprovação em duas etapas (quatro olhos).
- Gravar o usuário em cada evento de auditoria.

### 6. 🟠 Alto: prazo congelado no cadastro (semântica financeira)
**Problema:** o handler usa `receivable.term`, um valor **gravado** no recebível, em vez de calcular o prazo entre a **data da liquidação** e o vencimento. A unidade também é desconhecida: se a coluna estiver em dias, o expoente vira 90 em vez de 3.

**Impacto:** o valor presente não depende do dia em que o título é comprado. Um título cadastrado com 3 meses e liquidado dois meses depois é descontado por 3 meses em vez de 1. O deságio fica maior que o devido e o cedente recebe menos. Um título já vencido continua sendo liquidado como se tivesse prazo.

**Correção:**
- Calcular o prazo na liquidação, a partir de `today` (fuso de negócio) e `due_date`, com regra de arredondamento definida no SPEC.
- Recusar títulos vencidos.
- Usar a mesma função de prazo na simulação e na liquidação.

### 7. 🟠 Alto: ponto flutuante binário para dinheiro
**Problema:**
- `face_value / Math.pow(...)`, `presentValue / rate` e `toFixed(2)` rodam em `number` (IEEE-754).
- O `toFixed` arredonda a representação binária (`(1.005).toFixed(2) === "1.00"`) e não segue nenhuma política definida.
- `presentValue` é convertido em USD **sem arredondar antes**, então o arredondamento acontece no lugar errado.
- No `node-postgres`, colunas `NUMERIC` chegam como **string**, e `face_value / ...` só funciona por coerção implícita.

**Impacto:** diferenças de centavos não reproduzíveis, que viram divergência na conciliação contábil. É eliminatório pela própria régua do desafio.

**Correção:**
- Decimal exato (`decimal.js` ou `BigDecimal`) de ponta a ponta.
- HALF_EVEN com 2 casas só no resultado final de cada valor monetário.
- Coluna `NUMERIC(19,2)`.
- Valores trafegando como string no JSON.

### 8. 🟠 Alto: moeda não validada e valor gravado com moeda errada
**Problema:** só `"USD"` converte. Com `currency = "EUR"`, `"usd"` ou ausente, o valor **em BRL** é gravado rotulado como `'EUR'`, `'usd'` ou `'undefined'`. A resposta não informa em que moeda está o `amount`.

**Impacto:** o pagamento sai na moeda errada, com o valor da outra moeda.

**Correção:**
- Enum de moedas suportadas validado na entrada (`400` fora dele).
- Conversão explícita e obrigatória por moeda.
- Moeda devolvida junto com o valor.

### 9. 🟠 Alto: câmbio sem convenção, sem vigência, sem resiliência e sem registro
**Problema:**
- `getLatestRate("USD")` não diz o **sentido** da cotação. Se ela vier como "USD por 1 BRL" (≈ 0,18) em vez de "BRL por 1 USD" (≈ 5,43), `presentValue / rate` paga cerca de **30 vezes** o valor.
- Não há garantia de vigência: "latest" pode ser de semanas atrás.
- Não há timeout nem fallback.
- A cotação usada **não é gravada**.

**Impacto:** conversão invertida, ou cotação velha (risco cambial assumido sem decisão). Um provedor lento trava as requisições, e não é possível explicar o valor pago numa auditoria.

**Correção:**
- Par explícito (`USD/BRL` = BRL por 1 USD) com tipo próprio, sem `number` solto.
- Política de cotação: vigente no instante da liquidação, com idade máxima.
- Timeout, retry e circuit breaker; recusa com `503` **sem gravar nada** se não houver cotação confiável.
- Id, valor e vigência da cotação gravados na liquidação.

### 10. 🟠 Alto: regra por tipo com fallback silencioso
**Problema:** `type === "DUPLICATA" ? 1.5 : 2.5`. Qualquer outro tipo, seja novo, com erro de digitação ou `null`, recebe silenciosamente o spread do cheque. A regra de preço mora dentro do controller, duplicada em relação à simulação.

**Impacto:** um tipo novo entra em produção precificado errado, sem erro. A simulação e a liquidação podem divergir sem que ninguém perceba.

**Correção:**
- Strategy por tipo, com mapeamento exaustivo validado no startup: o sistema não sobe se algum tipo ficar sem regra.
- Um único motor de precificação, usado pela simulação e pela liquidação.

### 11. 🟡 Médio: liquidação não auditável
**Problema:** só são gravados `receivable_id`, `amount` e `currency`. Faltam:
- Valor presente, deságio, taxas e prazo.
- A cotação usada.
- Data da operação e `settled_at`.
- O autor e a chave de idempotência.

Nada impede um `UPDATE` posterior no registro.

**Impacto:** não é possível reconstruir nem defender um valor pago diante de auditoria, regulador ou do próprio cedente.

**Correção:**
- Registro imutável com o snapshot completo do cálculo.
- Trilha de eventos append-only gravada na mesma transação.
- Imutabilidade garantida **no banco** (trigger que bloqueia UPDATE e DELETE), não só na aplicação.

### 12. 🟡 Médio: casos de borda e erros assíncronos sem tratamento
**Problema:**
- Um recebível inexistente faz `queryOne` retornar `null`, e `receivable.type` lança `TypeError`.
- Uma falha em `getLatestRate` vira promise rejeitada.
- No Express 4, erro em handler `async` **não** chega ao error handler: a requisição fica pendurada até o timeout do cliente, que tende a fazer retry, o que volta ao item 1. Em Node ≥ 15, uma rejeição não tratada pode **derrubar o processo**.
- Também não há tratamento para recebível vencido, prazo zero ou negativo, nem valor de face inválido.

**Impacto:** requisições penduradas, retries que pagam em dobro, quedas do processo e títulos vencidos precificados com VP maior que o valor de face.

**Correção:**
- `404` explícito para recebível inexistente.
- Validação de prazo e recusa de vencidos.
- Wrapper ou framework que encaminhe erros assíncronos para um handler central.
- Testes de borda.

### 13. 🟢 Baixo: semântica HTTP, operabilidade e design
- `200` em vez de `201` com `Location`; corpo `{ok: true}` sem id da liquidação nem moeda.
- `SELECT *`.
- Nenhum log estruturado, métrica (liquidações por moeda e tipo, falhas do câmbio) ou correlation id.
- Constantes mágicas no handler.
- O controller acumula HTTP, regra de negócio e SQL, então nada disso é testável isoladamente.

---

## Prevenção sistêmica (para a classe de erro não voltar)
Medidas baratas, que não viram burocracia:
- **Golden cases no CI:** os itens 4, 6 e 7 teriam falhado no primeiro push.
- **Constraints no banco como última barreira:** `UNIQUE(receivable_id)`, `CHECK`s de valores e triggers de imutabilidade valem mesmo quando o código erra.
- **Lint:** proibir SQL por template string, `catch` vazio e `number` em módulos monetários (tipo `Money` obrigatório).
- **Teste de concorrência obrigatório** para qualquer endpoint que movimente dinheiro.
- **Checklist curto de PR para endpoints de dinheiro:** quem pode chamar? É idempotente? Está em transação? E sob concorrência? Fica auditado? O erro é propagado?
- **Revisão humana obrigatória de código financeiro gerado por IA**, avaliando a semântica (unidades, convenções, arredondamento) e não só se compila. Este trecho compila, passa num teste de happy path com mock e está errado em quase todo o resto.

## Como este repositório trata cada item
| # | Onde |
|---|---|
| 1 | `IdempotencyService` + `JdbcIdempotencyStore`; `@Version` em `ReceivableEntity`; `uk_settlement_receivable` (V4); teste de concorrência em `SettlementIT` |
| 2 | `SettlementService.settle`: uma transação para status, liquidação, auditoria e registro de idempotência; `GlobalExceptionHandler` (RFC 7807) |
| 3 | Spring Data JPA e `JdbcTemplate` com parâmetros; Bean Validation nos DTOs |
| 4, 10 | `PricingStrategy` + `PricingStrategyResolver` (falha no startup se faltar tipo); taxa base em configuração; golden cases em `PricingEngineTest` |
| 5 | **Fora do escopo** (ver DECISIONS.md: sem autenticação no case, com o caminho de evolução descrito) |
| 6 | `TermCalculator` com a data de hoje na liquidação; títulos vencidos recusados |
| 7 | `MoneyPolicy` (`BigDecimal`, DECIMAL128, HALF_EVEN); `NUMERIC(19,2)`; decimais como string no JSON |
| 8, 9 | Enum `Currency`; `CurrencyConverter` com convenção USD/BRL; `SettlementExchangeRateResolver` com Resilience4j; cotação gravada na liquidação |
| 11 | `settlement` e `audit_event` imutáveis por trigger (V3, V4) |
| 12 | `ResourceNotFoundException` → 404; validações de prazo e de entrada |
| 13 | `201` + `Location`; `CorrelationIdFilter`; métricas Micrometer; camadas api/application/domain/infrastructure |
