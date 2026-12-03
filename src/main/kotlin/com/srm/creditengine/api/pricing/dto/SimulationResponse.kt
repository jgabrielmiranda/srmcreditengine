package com.srm.creditengine.api.pricing.dto

import com.srm.creditengine.application.pricing.SimulationResult
import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.receivable.ReceivableType
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/** Saída de `POST /api/v1/pricing/simulations`: contrato achatado, sem expor os tipos internos do motor. */
data class SimulationResponse(
    val type: ReceivableType,
    val faceValue: BigDecimal,
    val operationDate: LocalDate,
    val dueDate: LocalDate,
    val termMonths: Int,
    val baseMonthlyRate: BigDecimal,
    val monthlySpread: BigDecimal,
    val monthlyRate: BigDecimal,
    val presentValue: BigDecimal,
    val discount: BigDecimal,
    val paymentCurrency: Currency,
    val paymentAmount: BigDecimal,
    val fxRate: BigDecimal?,
    val fxRateEffectiveAt: Instant?,
    val fxRateStale: Boolean,
) {
    companion object {
        fun from(result: SimulationResult): SimulationResponse {
            val priced = result.priced
            val quote = priced.quote
            return SimulationResponse(
                type = quote.type,
                faceValue = quote.faceValue,
                operationDate = priced.operationDate,
                dueDate = priced.dueDate,
                termMonths = quote.termMonths,
                baseMonthlyRate = quote.baseMonthlyRate,
                monthlySpread = quote.monthlySpread,
                monthlyRate = quote.monthlyRate,
                presentValue = quote.presentValue,
                discount = quote.discount,
                paymentCurrency = priced.paymentCurrency,
                paymentAmount = priced.paymentAmount,
                fxRate = priced.exchangeRate?.rate,
                fxRateEffectiveAt = priced.exchangeRate?.effectiveAt,
                fxRateStale = result.exchangeRateStale,
            )
        }
    }
}
