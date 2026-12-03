# AI_USAGE — engenharia da colaboração com IA

> **Rascunho preparado com a IA a partir do histórico real desta implementação.**
> As seções 3 e 4 precisam ser revisadas e completadas **pelo autor**, porque serão defendidas ao vivo.

Ferramenta: Claude Code (Claude Opus), em modo de planejamento antes de qualquer código.

## 1. Spec/plano estratégico entregue à IA
A IA não recebeu "faça o sistema". Recebeu um plano aprovado em etapas, cada uma com critério de pronto:
1. **Requisitos fechados antes do código**: stack (Kotlin/Spring Boot/Gradle KTS, Postgres, Next.js), SOLID, Strategy por tipo, BigDecimal com 2 casas, idempotência por header **e** chave natural, auditabilidade, nível-alvo Sênior.
2. **Ordem de construção guiada por risco**: motor de precificação com os **golden cases verdes primeiro**; depois câmbio, cadastro idempotente, liquidação (ACID + locking + auditoria), extrato, observabilidade e CI.
3. **Uma branch por funcionalidade**, com conventional commits explicando o porquê.
4. **Restrições explícitas**: nada de `float/double` em dinheiro, nenhuma exceção engolida, imutabilidade garantida no banco e não só na aplicação.

## 2. Casos concretos em que a IA errou e como foi detectado
| # | Erro | Como o processo detectou | Correção |
|---|---|---|---|
| 1 | **Fórmula errada na primeira proposta.** Antes de ler o enunciado completo, a IA propôs a taxa "por tipo" (1,5%/2,5% como taxa total, sem taxa base) e um terceiro tipo (CCB) inventado. | Leitura do enunciado e **aferição pelos golden cases**: com essa premissa, C1 daria R$ 95.631,70, não R$ 92.859,94. | Fórmula `VF/(1+base+spread)^n` com base 1% configurável; CCB removido. |
| 2 | **Mesma taxa com duas representações na API** (`"0.025"` na simulação, `"0.025000"` na liquidação lida do `NUMERIC(12,6)`). | **Teste de integração** contra Postgres real falhou. | Escala canônica de taxa (`MoneyPolicy.rate`, `RoundingMode.UNNECESSARY`) com falha no startup se a configuração tiver mais casas. |
| 3 | Uso de `io.github.resilience4j.decorators.Decorators`, que não vem no starter `resilience4j-spring-boot3`. | **Compilação** falhou. | Composição explícita `Retry(CircuitBreaker(TimeLimiter))`. |
| 4 | Formatação automática do ktlint produziu quebras ilegíveis (`hasMonetaryScale(\n faceValue,\n)`). | **Revisão humana do diff.** | Reescrita manual. |

## 3. O que decidi não delegar à IA (e por quê)
- *(autor: completar)* As premissas do SPEC.md (prazo arredondado para cima, câmbio vigente no instante da liquidação, recusar liquidação com cotação vencida). São decisões de negócio e de risco, não de código.
- *(autor: completar)* A conferência manual dos golden cases antes de confiar no teste.
- *(autor: completar)* A priorização do REVIEW.md por impacto financeiro.

## 4. Como validei o que a IA produziu
- Golden cases como teste parametrizado (critério objetivo, ao centavo).
- Testes de integração contra Postgres real: idempotência, concorrência (2 threads), imutabilidade por trigger e queda do câmbio com rollback.
- *(autor: completar com a sua própria revisão)*
