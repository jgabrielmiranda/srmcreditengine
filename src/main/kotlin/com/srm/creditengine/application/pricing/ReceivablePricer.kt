package com.srm.creditengine.application.pricing

import com.srm.creditengine.application.exchange.ExchangeRateView
import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.exchange.CurrencyConverter
import com.srm.creditengine.domain.pricing.PricingEngine
import com.srm.creditengine.domain.pricing.PricingQuote
import com.srm.creditengine.domain.pricing.TermCalculator
import com.srm.creditengine.domain.receivable.ReceivableType
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.LocalDate

data class PricedReceivable(
    val quote: PricingQuote,
    val operationDate: LocalDate,
    val dueDate: LocalDate,
    val paymentCurrency: Currency,
    /** Valor efetivamente pago ao cedente, na moeda de pagamento. */
    val paymentAmount: BigDecimal,
    /** Cotação usada (null quando o pagamento é em BRL). */
    val exchangeRate: ExchangeRateView?,
)

/**
 * Cálculo único usado pela simulação e pela liquidação, para que as duas nunca divirjam:
 * prazo -> motor (Strategy) -> conversão cambial do VP já arredondado.
 */
@Component
class ReceivablePricer(
    private val engine: PricingEngine,
    private val meterRegistry: MeterRegistry,
) {
    fun price(
        type: ReceivableType,
        faceValue: BigDecimal,
        operationDate: LocalDate,
        dueDate: LocalDate,
        paymentCurrency: Currency,
        exchangeRate: ExchangeRateView?,
    ): PricedReceivable {
        val sample = Timer.start(meterRegistry)
        try {
            val term = TermCalculator.monthsBetween(operationDate, dueDate)
            val quote = engine.price(type, faceValue, term)
            val usedRate = if (paymentCurrency == Currency.BRL) null else exchangeRate
            val paid = CurrencyConverter.fromBrl(quote.presentValue, paymentCurrency, usedRate?.rate)
            return PricedReceivable(quote, operationDate, dueDate, paymentCurrency, paid, usedRate)
        } finally {
            sample.stop(
                Timer
                    .builder("credit.engine.pricing")
                    .description("Latência do motor de precificação")
                    .tag("type", type.name)
                    .register(meterRegistry),
            )
        }
    }
}
