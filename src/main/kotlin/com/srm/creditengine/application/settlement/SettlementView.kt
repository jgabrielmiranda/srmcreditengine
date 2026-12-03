package com.srm.creditengine.application.settlement

import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.infrastructure.persistence.SettlementEntity
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class SettlementView(
    val id: UUID,
    val receivableId: UUID,
    val receivableType: ReceivableType,
    val assignorName: String,
    val assignorDocument: String,
    val operationDate: LocalDate,
    val dueDate: LocalDate,
    val termMonths: Int,
    val faceValue: BigDecimal,
    val baseMonthlyRate: BigDecimal,
    val monthlySpread: BigDecimal,
    val monthlyRate: BigDecimal,
    val presentValueBrl: BigDecimal,
    val discountBrl: BigDecimal,
    val paymentCurrency: Currency,
    val paymentAmount: BigDecimal,
    val fxRateId: UUID?,
    val fxRate: BigDecimal?,
    val fxRateEffectiveAt: Instant?,
    val idempotencyKey: String,
    val settledAt: Instant,
) {
    companion object {
        fun of(s: SettlementEntity) =
            SettlementView(
                s.getId(), s.receivableId, s.receivableType, s.assignorName, s.assignorDocument, s.operationDate, s.dueDate,
                s.termMonths, s.faceValue, s.baseMonthlyRate, s.monthlySpread, s.monthlyRate, s.presentValueBrl, s.discountBrl,
                s.paymentCurrency, s.paymentAmount, s.exchangeRateId, s.exchangeRate, s.exchangeRateEffectiveAt,
                s.idempotencyKey, s.settledAt,
            )
    }
}
