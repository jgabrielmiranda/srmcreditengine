# REVIEW — `POST /settlements` (Anexo A)

**Veredito: request changes.** Este endpoint não pode estar em produção. Os itens 1 a 4 sozinhos explicam o incidente do Anexo B (liquidações duplicadas) e ainda precificam todos os títulos de forma errada.

Os problemas estão ordenados por **impacto de negócio**.

---

### 1. 🔴 Crítico: liquidação não idempotente e sem controle de concorrência
**Problema:** nada impede liquidar o mesmo recebível duas vezes. Não há chave de idempotência, não se verifica `status = 'SETTLED'` antes de liquidar, não há lock nem constraint única em `settlements.receivable_id`. Um retry de rede, um duplo clique ou duas abas geram dois `INSERT`.
**Impacto:** pagamento em dobro ao cedente, que é perda financeira direta e difícil de reaver. É a causa raiz mais provável do Anexo B.
**Correção:** header `Idempotency-Key` com replay da resposta original; `UNIQUE (receivable_id)` em `settlements`; leitura do recebível com `version` (optimistic locking) ou `SELECT ... FOR UPDATE`, recusando com 409 se já estiver liquidado.

### 2. 🔴 Crítico: escrita fora de transação e erro engolido com `200 OK`
**Problema:** o `INSERT` e o `UPDATE` rodam em comandos separados, sem transação. Se o `UPDATE` falha, o `catch` vazio ("segue o jogo") mantém a liquidação gravada com o recebível ainda `PENDING`, e a API responde `200 { ok: true }`.
**Impacto:** estado inconsistente que **realimenta o item 1**: o recebível continua liquidável e a próxima tentativa paga de novo. Ninguém fica sabendo, porque não há log nem erro.
**Correção:** `BEGIN ... COMMIT` envolvendo as duas escritas (e a auditoria); nenhum `catch` vazio; falha resulta em 5xx com rollback.

### 3. 🔴 Crítico: SQL injection
**Problema:** `receivableId` e `currency` vêm do body e são interpolados no SQL (`WHERE id = ${receivableId}`, `'${currency}'`).
**Impacto:** `receivableId = "1 OR 1=1"` no `UPDATE` liquida **todos** os recebíveis; com `currency` é possível injetar qualquer comando. O comprometimento é total da base.
**Correção:** queries parametrizadas (`$1`), validação de schema da entrada e uma regra de lint que proíbe template string em chamadas de `db.query`.

### 4. 🔴 Crítico: fórmula com unidade errada (taxa de 100% + 150% a.m.)
**Problema:** `BASE_RATE = 1.0` e `spread = 1.5` são percentuais usados como fração: o divisor vira `(1 + 1 + 1.5)^n = 3.5^n`. Para 3 meses, R$ 100.000 vale R$ 2.332,36 em vez de R$ 92.859,94.
**Impacto:** todo o book é precificado com deságio de ~97%. Ou o cedente é lesado, ou, se alguém "corrigir" só um lado, o fundo é.
**Correção:** taxas como fração decimal (`0.01`, `0.015`) em decimal exato, com taxa base vinda de configuração versionada e **testes com golden cases** que pegariam isso na hora.

### 5. 🟠 Alto: ponto flutuante binário para dinheiro
**Problema:** `face_value / Math.pow(...)`, `presentValue / rate` e `toFixed(2)` rodam em `number` (IEEE-754). O `toFixed` arredonda a representação binária (`1.005.toFixed(2) === "1.00"`) e não segue nenhuma política definida. Além disso, `presentValue` sem arredondar é convertido em USD (arredondamento no lugar errado).
**Impacto:** diferenças de centavos não reproduzíveis, que viram divergência na conciliação contábil.
**Correção:** decimal exato (`decimal.js`/`BigDecimal`), HALF_EVEN com 2 casas só no resultado final, coluna `NUMERIC(19,2)`.

### 6. 🟠 Alto: moeda não validada e valor gravado com moeda errada
**Problema:** só `"USD"` converte. Com `currency = "EUR"` (ou `"usd"`), o valor **em BRL** é gravado rotulado como `'EUR'`.
**Impacto:** o pagamento sai na moeda errada, com o valor da outra moeda.
**Correção:** enum de moedas suportadas validado na entrada e conversão obrigatória e explícita por moeda.

### 7. 🟠 Alto: regra por tipo com fallback silencioso
**Problema:** `type === "DUPLICATA" ? 1.5 : 2.5`. Qualquer outro tipo (inclusive um novo ou com erro de digitação) recebe silenciosamente o spread do cheque.
**Impacto:** um tipo novo entra em produção precificado errado, sem erro.
**Correção:** padrão Strategy com mapeamento exaustivo por tipo, validado no startup (o sistema não sobe se um tipo não tem regra).

### 8. 🟠 Alto: câmbio sem vigência, sem resiliência e sem registro
**Problema:** `getLatestRate("USD")` não tem timeout nem fallback e não garante vigência (pode ser de semanas atrás). A taxa usada **não é gravada**, e uma exceção do serviço vira promise rejeitada sem resposta.
**Impacto:** liquidação com cotação velha (risco cambial), requisições penduradas e impossibilidade de explicar o valor pago numa auditoria.
**Correção:** política explícita de cotação (vigente no instante da liquidação, com idade máxima), timeout, retry e circuit breaker, recusa (503) sem gravar nada se não houver cotação confiável, e gravação do id, valor e vigência da cotação usada.

### 9. 🟡 Médio: liquidação não auditável
**Problema:** só são gravados `receivable_id`, `amount` e `currency`. Faltam VP, taxas, prazo, câmbio, timestamps e origem.
**Impacto:** não é possível reconstruir nem defender um valor pago perante auditoria ou regulador.
**Correção:** registro imutável com o snapshot completo do cálculo e trilha de eventos append-only, com imutabilidade garantida no banco (trigger), não só na aplicação.

### 10. 🟡 Médio: casos de borda sem tratamento
**Problema:** um recebível inexistente gera `TypeError` em `receivable.type`; recebível vencido, prazo zero ou negativo e `term` em unidade desconhecida não são tratados.
**Impacto:** 500s genéricos e precificação de títulos vencidos (VP > face com prazo negativo).
**Correção:** 404 explícito, validação de prazo, recusa de vencidos e testes de borda.

### 11. 🟢 Baixo: semântica HTTP e operabilidade
`200` em vez de `201` (com `Location`), corpo `{ok: true}` sem identificador da liquidação, `SELECT *`, nenhum log estruturado, métrica ou correlation id, e constantes mágicas no handler (o controller acumula as responsabilidades de HTTP, regra e SQL).

---

## Prevenção sistêmica (para a classe de erro não voltar)
- **Testes de aferição (golden cases) no CI**: os itens 4 e 5 teriam falhado no primeiro push.
- **Constraints no banco como última barreira**: `UNIQUE(receivable_id)`, `CHECK`s de valores e triggers de imutabilidade valem mesmo quando o código erra.
- **Lint**: proibir SQL por template string e `number` em módulos monetários (tipo `Money` obrigatório).
- **Checklist de PR para endpoints de dinheiro**: idempotência? transação? concorrência? auditoria? erro propagado?
- **Teste de concorrência obrigatório** para qualquer endpoint que movimente dinheiro.
- Revisão obrigatória por um segundo humano em código financeiro gerado por IA, avaliando a semântica e não só se a sintaxe compila.
