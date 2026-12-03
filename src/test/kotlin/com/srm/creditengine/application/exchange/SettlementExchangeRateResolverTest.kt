package com.srm.creditengine.application.exchange

import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.shared.ExchangeRateUnavailableException
import com.srm.creditengine.infrastructure.persistence.RateSource
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

class SettlementExchangeRateResolverTest {
    private val now = Instant.parse("2026-12-02T15:00:00Z")
    private val calendar = BusinessCalendar(Clock.fixed(now, ZoneOffset.UTC), ZoneId.of("America/Sao_Paulo"))
    private val exchangeRates = mockk<ExchangeRateService>()
    private val properties =
        ExchangeRateProperties(
            maxStaleRateAge = Duration.ofHours(24),
            external = ExchangeRateProperties.External(true, ExchangeRateProperties.Mock(BigDecimal("5.4321"), Duration.ZERO, 0.0)),
        )
    private val meters = SimpleMeterRegistry()

    private fun rate(
        age: Duration,
        value: String = "5.50000000",
    ) = ExchangeRateView(
        UUID.randomUUID(),
        Currency.USD,
        Currency.BRL,
        BigDecimal(value),
        now.minus(age),
        RateSource.MANUAL,
        now.minus(age),
    )

    private fun resolver(external: ExternalExchangeRateProvider?) =
        SettlementExchangeRateResolver(
            exchangeRates,
            external,
            properties,
            calendar,
            meters,
        )

    @Test
    fun `usa a cotacao vigente cadastrada quando esta fresca, sem chamar o provedor`() {
        val fresh = rate(Duration.ofHours(1))
        val external = mockk<ExternalExchangeRateProvider>()
        every { exchangeRates.findCurrent(Currency.USD, Currency.BRL) } returns fresh

        assertEquals(fresh, resolver(external).resolveUsdBrl())
        verify(exactly = 0) { external.fetchUsdBrl() }
    }

    @Test
    fun `cotacao vencida e atualizada no provedor e gravada como nova vigencia`() {
        val stale = rate(Duration.ofHours(30))
        val refreshed = rate(Duration.ZERO, "5.43210000")
        every { exchangeRates.findCurrent(Currency.USD, Currency.BRL) } returns stale
        every {
            exchangeRates.register(Currency.USD, Currency.BRL, BigDecimal("5.43210000"), now, RateSource.EXTERNAL_PROVIDER)
        } returns refreshed

        val result = resolver { ExternalExchangeRateQuote(BigDecimal("5.4321"), now) }.resolveUsdBrl()

        assertEquals(refreshed, result)
    }

    @Test
    fun `provedor fora do ar com cotacao vencida gera 503 e conta a falha`() {
        every { exchangeRates.findCurrent(Currency.USD, Currency.BRL) } returns rate(Duration.ofHours(30))

        assertThrows<ExchangeRateUnavailableException> {
            resolver { throw IllegalStateException("timeout") }.resolveUsdBrl()
        }
        assertEquals(1.0, meters.get("credit.engine.fx.provider.failures").counter().count())
        verify(exactly = 0) { exchangeRates.register(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `sem cotacao e sem provedor configurado gera 503`() {
        every { exchangeRates.findCurrent(Currency.USD, Currency.BRL) } returns null
        assertThrows<ExchangeRateUnavailableException> { resolver(null).resolveUsdBrl() }
    }
}
