package com.srm.creditengine.api.exchange.dto

import com.srm.creditengine.domain.exchange.Currency
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.Instant

/** Entrada de `POST /api/v1/exchange-rates`. Campos anuláveis para que a Bean Validation reporte o erro por campo. */
data class RegisterExchangeRateRequest(
    @field:NotNull val baseCurrency: Currency?,
    @field:NotNull val quoteCurrency: Currency?,
    @field:NotNull
    @field:DecimalMin(value = "0", inclusive = false)
    @field:Digits(integer = 10, fraction = 8)
    val rate: BigDecimal?,
    /** Início da vigência. Ausente = agora. Pode ser futura (vigência agendada). */
    val effectiveAt: Instant? = null,
)
