package com.srm.creditengine.application.exchange

import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.shared.ExchangeRateUnavailableException
import com.srm.creditengine.infrastructure.persistence.RateSource
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant

/** Porta para o provedor externo de cotações (mockado; ver infrastructure.exchange). */
fun interface ExternalExchangeRateProvider {
    fun fetchUsdBrl(): ExternalExchangeRateQuote
}

data class ExternalExchangeRateQuote(
    val rate: BigDecimal,
    val quotedAt: Instant,
)

@ConfigurationProperties("fx")
data class ExchangeRateProperties(
    /** Idade máxima de uma cotação armazenada para ainda ser usada numa liquidação. */
    val maxStaleRateAge: Duration,
    val external: External,
) {
    data class External(
        val enabled: Boolean,
        val mock: Mock,
    )

    data class Mock(
        val rate: BigDecimal,
        val latency: Duration,
        val failureRate: Double,
    )
}

/**
 * Política de cotação na liquidação (SPEC.md, premissa "qual câmbio vale"):
 *
 * 1. Vale a cotação **vigente no instante da liquidação** (a de maior vigência <= agora), cadastrada pela mesa.
 * 2. Se ela estiver mais velha que `fx.max-stale-rate-age`, tenta atualizar no provedor externo
 *    (timeout + retry + circuit breaker); a cotação obtida é gravada como nova vigência, para auditoria.
 * 3. Se não há cotação fresca e o provedor falha: ExchangeRateUnavailableException (503). Como isso ocorre
 *    dentro da transação da liquidação, nada é gravado: não existe liquidação "pela metade".
 */
@Component
class SettlementExchangeRateResolver(
    private val exchangeRates: ExchangeRateService,
    private val external: ExternalExchangeRateProvider?,
    private val properties: ExchangeRateProperties,
    private val calendar: BusinessCalendar,
    meterRegistry: MeterRegistry,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val providerFailures: Counter =
        Counter
            .builder("credit.engine.fx.provider.failures")
            .description("Falhas ao consultar o provedor externo de câmbio")
            .register(meterRegistry)

    fun resolveUsdBrl(): ExchangeRateView {
        val current = exchangeRates.findCurrent(Currency.USD, Currency.BRL)
        if (current != null && isFresh(current)) return current

        if (external == null) throw unavailable(current)
        val quote =
            try {
                external.fetchUsdBrl()
            } catch (ex: Exception) {
                providerFailures.increment()
                log.warn("Provedor de câmbio indisponível ({}); cotação armazenada está vencida ou ausente", ex.javaClass.simpleName)
                throw unavailable(current)
            }
        val now = calendar.now()
        return exchangeRates.register(
            base = Currency.USD,
            quote = Currency.BRL,
            rate = quote.rate.setScale(ExchangeRateService.RATE_SCALE, RoundingMode.HALF_EVEN),
            effectiveAt = minOf(quote.quotedAt, now),
            source = RateSource.EXTERNAL_PROVIDER,
        )
    }

    fun isFresh(rate: ExchangeRateView): Boolean = Duration.between(rate.effectiveAt, calendar.now()) <= properties.maxStaleRateAge

    private fun unavailable(current: ExchangeRateView?) =
        ExchangeRateUnavailableException(
            if (current == null) {
                "Não há cotação USD/BRL cadastrada e o provedor externo está indisponível"
            } else {
                "Cotação USD/BRL vigente (${current.effectiveAt}) está vencida e o provedor externo está indisponível"
            },
        )
}
