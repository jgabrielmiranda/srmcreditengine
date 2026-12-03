package com.srm.creditengine.api.pricing.dto

import com.srm.creditengine.domain.money.MoneyPolicy
import com.srm.creditengine.domain.pricing.PricingStrategy
import com.srm.creditengine.domain.receivable.ReceivableType
import java.math.BigDecimal

/** Item de `GET /api/v1/receivable-types`. Taxas na escala canônica de 6 casas. */
data class ReceivableTypeResponse(
    val type: ReceivableType,
    val description: String,
    val baseMonthlyRate: BigDecimal,
    val monthlySpread: BigDecimal,
    val monthlyRate: BigDecimal,
) {
    companion object {
        fun of(
            strategy: PricingStrategy,
            baseMonthlyRate: BigDecimal,
        ) = ReceivableTypeResponse(
            type = strategy.type,
            description = strategy.type.description,
            baseMonthlyRate = MoneyPolicy.rate(baseMonthlyRate),
            monthlySpread = MoneyPolicy.rate(strategy.monthlySpread),
            monthlyRate = MoneyPolicy.rate(strategy.monthlyRate(baseMonthlyRate)),
        )
    }
}
