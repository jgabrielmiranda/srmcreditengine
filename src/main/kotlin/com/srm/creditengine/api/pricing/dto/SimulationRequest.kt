package com.srm.creditengine.api.pricing.dto

import com.srm.creditengine.domain.exchange.Currency
import com.srm.creditengine.domain.receivable.ReceivableType
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.LocalDate

/** Entrada de `POST /api/v1/pricing/simulations`. */
data class SimulationRequest(
    @field:NotNull val type: ReceivableType?,
    @field:NotNull
    @field:DecimalMin("0.01")
    @field:Digits(integer = 15, fraction = 2)
    val faceValue: BigDecimal?,
    @field:NotNull val dueDate: LocalDate?,
    @field:NotNull val paymentCurrency: Currency?,
)
