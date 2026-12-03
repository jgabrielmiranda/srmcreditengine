package com.srm.creditengine.domain.exchange

import com.srm.creditengine.domain.money.MoneyPolicy
import com.srm.creditengine.domain.shared.InvalidPricingInputException
import java.math.BigDecimal

/**
 * Conversão do valor presente (sempre apurado em BRL) para a moeda de pagamento.
 *
 * Convenção de cotação: `brlPerUsd` = quantos reais vale 1 dólar (ex.: 5.4321).
 * Portanto BRL -> USD divide. O valor de entrada já deve estar arredondado (premissa dos golden cases);
 * o resultado é arredondado uma única vez, ao final.
 */
object CurrencyConverter {
    fun fromBrl(
        amountBrl: BigDecimal,
        target: Currency,
        brlPerUsd: BigDecimal?,
    ): BigDecimal =
        when (target) {
            Currency.BRL -> amountBrl
            Currency.USD -> {
                if (brlPerUsd == null || brlPerUsd.signum() <= 0) {
                    throw InvalidPricingInputException("Cotação USD/BRL positiva é obrigatória para pagamento em USD")
                }
                MoneyPolicy.round(amountBrl.divide(brlPerUsd, MoneyPolicy.CALCULATION))
            }
        }
}
