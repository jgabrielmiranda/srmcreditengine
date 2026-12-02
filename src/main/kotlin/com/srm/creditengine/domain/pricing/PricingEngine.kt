package com.srm.creditengine.domain.pricing

import com.srm.creditengine.domain.money.MoneyPolicy
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.domain.shared.InvalidPricingInputException
import java.math.BigDecimal

data class PricingQuote(
    val type: ReceivableType,
    val faceValue: BigDecimal,
    val termMonths: Int,
    val baseMonthlyRate: BigDecimal,
    val monthlySpread: BigDecimal,
    val monthlyRate: BigDecimal,
    /** Valor presente em BRL, já arredondado (HALF_EVEN, 2 casas). */
    val presentValue: BigDecimal,
    /** Deságio = valor de face - valor presente (diferença de dois valores com 2 casas: exata). */
    val discount: BigDecimal,
)

/**
 * Motor de precificação: valida a entrada, delega a regra à Strategy do tipo e apura o deságio.
 * Não conhece câmbio nem persistência.
 */
class PricingEngine(
    private val resolver: PricingStrategyResolver,
    private val baseMonthlyRate: BigDecimal,
) {
    init {
        require(baseMonthlyRate.signum() >= 0) { "Taxa base não pode ser negativa" }
        // Falha no startup se a taxa configurada tiver mais casas que a escala de armazenamento.
        MoneyPolicy.rate(baseMonthlyRate)
    }

    fun price(
        type: ReceivableType,
        faceValue: BigDecimal,
        termMonths: Int,
    ): PricingQuote {
        if (faceValue.signum() <= 0) throw InvalidPricingInputException("Valor de face deve ser positivo")
        if (!MoneyPolicy.hasMonetaryScale(faceValue)) {
            throw InvalidPricingInputException("Valor de face deve ter no máximo 2 casas decimais")
        }
        if (termMonths !in 0..MAX_TERM_MONTHS) {
            throw InvalidPricingInputException("Prazo deve estar entre 0 e $MAX_TERM_MONTHS meses")
        }

        val strategy = resolver.resolve(type)
        val rate = strategy.monthlyRate(baseMonthlyRate)
        val face = MoneyPolicy.round(faceValue)
        val presentValue = strategy.presentValue(face, rate, termMonths)
        return PricingQuote(
            type = type,
            faceValue = face,
            termMonths = termMonths,
            baseMonthlyRate = MoneyPolicy.rate(baseMonthlyRate),
            monthlySpread = MoneyPolicy.rate(strategy.monthlySpread),
            monthlyRate = MoneyPolicy.rate(rate),
            presentValue = presentValue,
            discount = face.subtract(presentValue),
        )
    }

    companion object {
        const val MAX_TERM_MONTHS = 360
    }
}
