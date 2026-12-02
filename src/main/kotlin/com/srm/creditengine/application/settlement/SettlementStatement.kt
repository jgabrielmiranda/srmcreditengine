package com.srm.creditengine.application.settlement

import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.receivable.ReceivableType
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class StatementFilter(
    /** Intervalo [from, to) em instantes, já convertido da data de negócio. */
    val from: Instant,
    val to: Instant,
    val assignorDocument: String? = null,
    val paymentCurrency: Currency? = null,
)

data class StatementLine(
    val settlementId: UUID,
    val receivableId: UUID,
    val receivableType: ReceivableType,
    val assignorName: String,
    val assignorDocument: String,
    val dueDate: LocalDate,
    val termMonths: Int,
    val faceValue: BigDecimal,
    val presentValueBrl: BigDecimal,
    val discountBrl: BigDecimal,
    val paymentCurrency: Currency,
    val paymentAmount: BigDecimal,
    val fxRate: BigDecimal?,
    val settledAt: Instant,
)

/** Totais por moeda de pagamento: somar USD com BRL não faz sentido financeiro. */
data class StatementTotal(
    val paymentCurrency: Currency,
    val count: Long,
    val faceValue: BigDecimal,
    val presentValueBrl: BigDecimal,
    val discountBrl: BigDecimal,
    val paymentAmount: BigDecimal,
)

data class StatementPage(
    val lines: List<StatementLine>,
    val totalElements: Long,
    val totals: List<StatementTotal>,
)

/** Rota analítica: leitura direta por SQL nativo (atalho de duas camadas, sem ORM). */
interface SettlementStatementQuery {
    fun find(
        filter: StatementFilter,
        page: Int,
        size: Int,
    ): StatementPage
}
