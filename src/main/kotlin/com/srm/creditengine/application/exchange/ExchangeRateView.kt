package com.srm.creditengine.application.exchange

import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.infrastructure.persistence.ExchangeRateEntity
import com.srm.creditengine.infrastructure.persistence.RateSource
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class ExchangeRateView(
    val id: UUID,
    val baseCurrency: Currency,
    val quoteCurrency: Currency,
    val rate: BigDecimal,
    val effectiveAt: Instant,
    val source: RateSource,
    val createdAt: Instant,
) {
    companion object {
        fun of(
            e: ExchangeRateEntity,
        ) = ExchangeRateView(e.getId(), e.baseCurrency, e.quoteCurrency, e.rate, e.effectiveAt, e.source, e.createdAt)
    }
}
