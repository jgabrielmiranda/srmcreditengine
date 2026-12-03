package com.srm.creditengine.infrastructure.persistence

import com.srm.creditengine.domain.exchange.Currency
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

enum class RateSource {
    SEED,
    MANUAL,
    EXTERNAL_PROVIDER,
}

@Entity
@Immutable
@Table(name = "exchange_rate")
class ExchangeRateEntity(
    @Id private val id: UUID,
    @Enumerated(EnumType.STRING) @Column(name = "base_currency") val baseCurrency: Currency,
    @Enumerated(EnumType.STRING) @Column(name = "quote_currency") val quoteCurrency: Currency,
    @Column(precision = 18, scale = 8) val rate: BigDecimal,
    @Column(name = "effective_at") val effectiveAt: Instant,
    @Enumerated(EnumType.STRING) val source: RateSource,
    @Column(name = "created_at") val createdAt: Instant,
) : AssignedIdEntity() {
    override fun getId(): UUID = id
}

interface ExchangeRateRepository : JpaRepository<ExchangeRateEntity, UUID> {
    fun findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveAtLessThanEqualOrderByEffectiveAtDescCreatedAtDesc(
        base: Currency,
        quote: Currency,
        at: Instant,
    ): ExchangeRateEntity?

    fun findByBaseCurrencyAndQuoteCurrency(
        base: Currency,
        quote: Currency,
        pageable: Pageable,
    ): Page<ExchangeRateEntity>
}
