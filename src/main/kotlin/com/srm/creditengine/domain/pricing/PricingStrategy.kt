package com.srm.creditengine.domain.pricing

import com.srm.creditengine.domain.money.MoneyPolicy
import com.srm.creditengine.domain.receivable.ReceivableType
import java.math.BigDecimal

/**
 * Regra de precificação de um tipo de recebível (padrão Strategy).
 *
 * O comportamento padrão é o desconto composto do enunciado:
 *   VP = VF / (1 + taxaBase + spread) ^ prazoEmMeses
 * Um tipo com regra diferente (ex.: carência, taxa por faixa de prazo) sobrescreve [monthlyRate]
 * ou [presentValue] sem que o motor ou os demais tipos mudem (Open/Closed).
 */
interface PricingStrategy {
    val type: ReceivableType

    /** Spread mensal do tipo como fração decimal (0.015 = 1,5% a.m.). */
    val monthlySpread: BigDecimal

    fun monthlyRate(baseMonthlyRate: BigDecimal): BigDecimal = baseMonthlyRate.add(monthlySpread)

    fun presentValue(
        faceValue: BigDecimal,
        monthlyRate: BigDecimal,
        termMonths: Int,
    ): BigDecimal {
        // (1 + i)^n com n inteiro é exato dentro dos 34 dígitos do DECIMAL128; arredonda só no fim.
        val factor = BigDecimal.ONE.add(monthlyRate).pow(termMonths, MoneyPolicy.CALCULATION)
        return MoneyPolicy.round(faceValue.divide(factor, MoneyPolicy.CALCULATION))
    }
}
