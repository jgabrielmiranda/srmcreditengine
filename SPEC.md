# SPEC — SRM Credit Engine

Especificação escrita **antes** do código. Para cada ambiguidade do enunciado há uma premissa adotada; elas aparecem no código como comentários que referenciam este arquivo.

## 1. Premissas adotadas

| # | Ambiguidade | Premissa | Por quê |
|---|---|---|---|
| P1 | Unidade do prazo | **Meses inteiros**, juros compostos mensais. A partir de datas, o prazo é a quantidade de meses civis entre a data da operação e o vencimento, **arredondada para cima** quando sobra fração (02/12→02/03 = 3; 02/12→03/03 = 4). | Mesma unidade dos golden cases. Arredondar para cima é conservador para o fundo: dias extras de exposição nunca ficam sem desconto. Usar dias/30 com expoente fracionário foi descartado porque não reproduz os golden cases e exige `pow` não inteiro (perda de exatidão). |
| P2 | Origem e valor da taxa base | **1,00% a.m.**, a mesma para todos os tipos e configurável (`pricing.base-monthly-rate`). O spread pertence ao tipo (Strategy). | A taxa base representa o custo de capital do fundo (o que muda por decisão de comitê), e o spread representa o risco do ativo (o que muda por tipo). |
| P3 | Unidade das taxas | Frações decimais (`0.01` = 1%). | O Anexo A mostra o erro de `BASE_RATE = 1.0` (= 100% a.m.). |
| P4 | Política de arredondamento | `HALF_EVEN`, 2 casas, **somente no resultado final** de cada valor publicado (VP, valor pago). | Premissa dos golden cases; banker's rounding elimina o viés sistemático para cima em grandes volumes. |
| P5 | Qual câmbio vale na liquidação | A cotação **vigente no instante da liquidação** (maior `effective_at` ≤ agora), cadastrada pela mesa. Se estiver mais velha que 24h (`fx.max-stale-rate-age`), o sistema tenta atualizar no provedor externo; se não conseguir, a liquidação é **recusada (503)**. | A liquidação é D0: o fundo compra a moeda hoje. A data de vencimento não tem relação com o pagamento ao cedente. Liquidar com uma cotação velha transfere risco cambial silenciosamente. |
| P6 | Moeda do título | O valor de face é sempre em **BRL**; a moeda de pagamento é BRL ou USD. A cotação é expressa como **BRL por 1 USD**, então BRL→USD divide. | Cenário descrito ("título em BRL, pagamento em USD"). Títulos em USD seriam uma extensão (nova Strategy de conversão). |
| P7 | Base da conversão | O VP em BRL **já arredondado** é dividido pela cotação e arredondado de novo (HALF_EVEN). | Premissa do golden case C3; o valor em BRL é o que fica contabilizado. |
| P8 | Simulação × liquidação | A simulação é stateless e usa a cotação armazenada. A liquidação **reprecifica** na data da liquidação; os dois usam o mesmo `ReceivablePricer`. | Uma simulação feita ontem não pode fixar o preço de hoje. |
| P9 | Cadastro × liquidação | São dois passos: cadastro (`PENDING`) e liquidação (`SETTLED`, estado final). Um recebível vencido não é liquidável (422). | Permite a esteira cadastro→aprovação→liquidação e torna explícito o recurso disputado na concorrência. |
| P10 | Fuso | A data de negócio segue `America/Sao_Paulo`; os timestamps são UTC (`TIMESTAMPTZ`). | Evita que o "hoje" da mesa mude às 21h. |
| P11 | Unicidade do título | A chave natural é (tipo, número do documento, CPF/CNPJ do cedente). | O mesmo título não pode ser cedido duas vezes, mesmo com Idempotency-Keys diferentes. |

## 2. Perguntas que eu faria ao negócio
1. A taxa base é única ou varia por cedente/rating? Quem a altera, com qual alçada, e a partir de quando passa a valer?
2. Prazo: meses civis com fração para cima é aceito? Existe D+N de liquidação financeira ou dias úteis (calendário ANBIMA)?
3. Qual é a fonte oficial de câmbio (PTAX de fechamento, cotação de mesa, spread cambial)? Qual é a tolerância de "frescor"?
4. Existe liquidação parcial, cancelamento ou estorno? (Hoje: não. Um estorno seria um lançamento novo, nunca uma alteração.)
5. É necessária dupla aprovação (maker-checker) acima de um valor?
6. Existem limites de concentração por cedente/sacado?
7. Por quanto tempo a trilha de auditoria precisa ser retida (CVM/BACEN)?

## 3. Precisão numérica

| Onde | Tipo | Escala / regra |
|---|---|---|
| Aplicação (cálculo) | `BigDecimal` + `MathContext.DECIMAL128` (34 dígitos) | `(1+i)^n` com `n` inteiro é exato; a divisão é em DECIMAL128 |
| Aplicação (resultado) | `BigDecimal` | `setScale(2, HALF_EVEN)` uma única vez, ao final (`MoneyPolicy.round`) |
| Taxas | `BigDecimal` | escala 6 (`MoneyPolicy.rate`, `UNNECESSARY`: falha em vez de arredondar) |
| Banco (dinheiro) | `NUMERIC(19,2)` | `CHECK (present_value_brl + discount_brl = face_value)` |
| Banco (taxas / câmbio) | `NUMERIC(12,6)` / `NUMERIC(18,8)` | |
| API (JSON) | **string** decimal (`"92859.94"`) | evita parse para IEEE-754 no cliente |
| Frontend | string; só formatação (`Intl.NumberFormat`) | nenhuma aritmética monetária no cliente |

O deságio é `VF − VP`, uma diferença entre dois valores de 2 casas, logo exata e sem novo arredondamento.

## 4. Critérios de aceite

**Corretude**
- Golden cases C1–C3 reproduzidos ao centavo em teste automatizado (`GoldenCasesTest`).
- Nenhum `float`/`double` em caminho monetário (no backend e no frontend).

**Integridade**
- Retry, duplo clique ou requisições concorrentes nunca geram duas liquidações (Idempotency-Key + `@Version` + `UNIQUE(receivable_id)`), com teste de concorrência.
- Liquidação ACID: falha em qualquer etapa (inclusive no câmbio) não grava nada.
- A liquidação, a trilha de auditoria e as cotações são imutáveis **no banco** (triggers); os dados do recebível também, exceto o avanço de status.

**Usabilidade**
- Simulação em tempo real (debounce de 400 ms) com o valor líquido na moeda de pagamento e o aviso de cotação vencida.
- Erros exibidos por campo (`errors[]` do ProblemDetail) e mensagens de negócio legíveis.
- Botão de cadastrar/liquidar desabilitado durante o envio; a mesma Idempotency-Key é reutilizada em retry.

**Segurança**
- Todo SQL é parametrizado; a entrada é validada (Bean Validation) e o JSON rejeita campos desconhecidos.
- Um 5xx nunca expõe stack trace; o `correlationId` permite o rastreio nos logs.
- CORS restrito à origem do painel. *Autenticação está fora do escopo do case (ver DECISIONS.md).*

**Desempenho** (máquina de desenvolvimento, sem provedor externo)
- Simulação: p95 < 50 ms no servidor (métrica `credit_engine_pricing_seconds`).
- Liquidação: p95 < 300 ms; com provedor externo, limitado pelo timeout de 2 s × 3 tentativas.
- Extrato: paginado no servidor e coberto pelos índices `ix_settlement_*`, sem JOIN.
