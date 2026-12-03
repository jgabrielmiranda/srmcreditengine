package com.srm.creditengine.application.pricing

import com.srm.creditengine.application.exchange.ExchangeRateService
import com.srm.creditengine.application.exchange.SettlementExchangeRateResolver
import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.receivable.ReceivableType
import com.srm.creditengine.domain.shared.ExchangeRateUnavailableException
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Simulação em tempo real do painel. Stateless e sem efeitos colaterais: usa apenas a cotação
 * armazenada (nunca chama o provedor externo a cada tecla digitada).
 */
@Service
class PricingSimulationService(
    private val pricer: ReceivablePricer,
    private val exchangeRates: ExchangeRateService,
    private val exchangeRateResolver: SettlementExchangeRateResolver,
    private val calendar: BusinessCalendar,
) {
    fun simulate(
        type: ReceivableType,
        faceValue: BigDecimal,
        dueDate: LocalDate,
        paymentCurrency: Currency,
    ): SimulationResult {
        val exchangeRate =
            if (paymentCurrency == Currency.USD) {
                exchangeRates.findCurrent(Currency.USD, Currency.BRL)
                    ?: throw ExchangeRateUnavailableException("Não há cotação USD/BRL cadastrada")
            } else {
                null
            }
        val priced = pricer.price(type, faceValue, calendar.today(), dueDate, paymentCurrency, exchangeRate)
        return SimulationResult(priced, exchangeRateStale = exchangeRate != null && !exchangeRateResolver.isFresh(exchangeRate))
    }
}
