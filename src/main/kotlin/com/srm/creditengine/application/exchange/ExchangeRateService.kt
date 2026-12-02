package com.srm.creditengine.application.exchange

import com.srm.creditengine.application.shared.BusinessCalendar
import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.shared.InvalidPricingInputException
import com.srm.creditengine.domain.shared.ResourceNotFoundException
import com.srm.creditengine.domain.shared.UnsupportedCurrencyPairException
import com.srm.creditengine.infrastructure.persistence.ExchangeRateEntity
import com.srm.creditengine.infrastructure.persistence.ExchangeRateRepository
import com.srm.creditengine.infrastructure.persistence.RateSource
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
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

/**
 * Gestão de câmbio. Só o par USD/BRL é suportado (cotação = BRL por 1 USD).
 * Cotações são imutáveis: uma correção é uma nova vigência, preservando o histórico usado em liquidações passadas.
 */
@Service
class ExchangeRateService(
    private val repository: ExchangeRateRepository,
    private val calendar: BusinessCalendar,
) {
    @Transactional
    fun register(
        base: Currency,
        quote: Currency,
        rate: BigDecimal,
        effectiveAt: Instant?,
        source: RateSource = RateSource.MANUAL,
    ): ExchangeRateView {
        requireSupportedPair(base, quote)
        if (rate.signum() <= 0) throw InvalidPricingInputException("Cotação deve ser positiva")
        if (rate.stripTrailingZeros().scale() > RATE_SCALE) throw InvalidPricingInputException("Cotação aceita no máximo $RATE_SCALE casas")
        val now = calendar.now()
        val entity =
            ExchangeRateEntity(
                id = UUID.randomUUID(),
                baseCurrency = base,
                quoteCurrency = quote,
                rate = rate.setScale(RATE_SCALE),
                effectiveAt = effectiveAt ?: now,
                source = source,
                createdAt = now,
            )
        return ExchangeRateView.of(repository.save(entity))
    }

    @Transactional(readOnly = true)
    fun current(
        base: Currency,
        quote: Currency,
    ): ExchangeRateView = findCurrent(base, quote) ?: throw ResourceNotFoundException("Cotação vigente", "$base/$quote")

    @Transactional(readOnly = true)
    fun findCurrent(
        base: Currency = Currency.USD,
        quote: Currency = Currency.BRL,
    ): ExchangeRateView? {
        requireSupportedPair(base, quote)
        return repository
            .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveAtLessThanEqualOrderByEffectiveAtDescCreatedAtDesc(
                base,
                quote,
                calendar.now(),
            )
            ?.let(ExchangeRateView::of)
    }

    @Transactional(readOnly = true)
    fun history(
        base: Currency,
        quote: Currency,
        page: Int,
        size: Int,
    ): Page<ExchangeRateView> {
        requireSupportedPair(base, quote)
        val pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("effectiveAt"), Sort.Order.desc("createdAt")))
        return repository.findByBaseCurrencyAndQuoteCurrency(base, quote, pageable).map(ExchangeRateView::of)
    }

    private fun requireSupportedPair(
        base: Currency,
        quote: Currency,
    ) {
        if (base != Currency.USD || quote != Currency.BRL) {
            throw UnsupportedCurrencyPairException("Par $base/$quote não suportado. Use USD/BRL (reais por 1 dólar).")
        }
    }

    companion object {
        const val RATE_SCALE = 8
    }
}
